package com.worive.colorpicker.client.color;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;
import java.util.function.IntFunction;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

import net.minecraft.block.Block;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.IBlockAccess;

final class TextureColors {

    private static final int FIRST_HORIZONTAL_SIDE = 2;
    private static final double CONTRAST_DISTANCE_SQUARED = 0.18 * 0.18;
    private static final CompletableFuture<PixelColor> MISSING = CompletableFuture.completedFuture(null);
    private static final long MAX_BACKGROUND_PAUSE_NANOS = 50_000_000;

    private final Map<ResourceLocation, CompletableFuture<PixelColor>> textures = new HashMap<>();
    private IResourceManager resources;
    private volatile boolean foreground;
    private volatile Thread worker;
    private final Executor decoder = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ColorPicker texture decoder");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        worker = thread;
        return thread;
    });

    void setForeground(boolean active) {
        if (foreground != active) {
            foreground = active;
            if (active) {
                LockSupport.unpark(worker);
            }
        }
    }

    void reload(IResourceManager resources) {
        cancelPending();
        textures.clear();
        this.resources = resources;
    }

    void cancelPending() {
        textures.values()
            .removeIf(future -> !future.isDone() && future.cancel(false));
    }

    Integer sampleItem(ItemStack stack) {
        Item item = stack.getItem();
        String folder = item.getSpriteNumber() == 0 ? "blocks" : "items";
        IIcon icon = item.getIconIndex(stack);
        PixelColor pixel = texture(texturePath(icon, folder), false).join();
        return pixel == null ? null : pixel.tint(item.getColorFromItemStack(stack, 0));
    }

    Faces faces(Block block, int metadata, int tint) {
        return faceTextures(block, metadata, false).colors(tint);
    }

    Faces worldFaces(Block block, IBlockAccess world, int x, int y, int z, int tint) {
        return faceTextures(side -> block.getIcon(world, x, y, z, side), false).colors(tint);
    }

    FaceTextures faceTextures(Block block, int metadata, boolean background) {
        return faceTextures(side -> block.getIcon(side, metadata), background);
    }

    private FaceTextures faceTextures(IntFunction<IIcon> icons, boolean background) {
        List<CompletableFuture<PixelColor>> pixels = new ArrayList<>(6);
        for (int side = 0; side < 6; side++) {
            pixels.add(texture(texturePath(icons.apply(side), "blocks"), background));
        }
        return new FaceTextures(pixels);
    }

    private static ResourceLocation texturePath(IIcon icon, String folder) {
        String iconName = icon == null ? null : icon.getIconName();
        if (iconName == null) {
            return null;
        }
        ResourceLocation name = new ResourceLocation(iconName);
        return new ResourceLocation(
            name.getResourceDomain(),
            "textures/" + folder + "/" + name.getResourcePath() + ".png");
    }

    private CompletableFuture<PixelColor> texture(ResourceLocation path, boolean background) {
        if (path == null) {
            return MISSING;
        }
        CompletableFuture<PixelColor> cached = textures.get(path);
        if (cached != null) {
            // The eyedropper can sample while the decoder still has a queue.
            if (!background && !cached.isDone()) {
                cached.complete(readTexture(path));
            }
            return cached;
        }
        cached = background ? decodeLater(path) : CompletableFuture.completedFuture(readTexture(path));
        textures.put(path, cached);
        return cached;
    }

    private CompletableFuture<PixelColor> decodeLater(ResourceLocation path) {
        InputStream resolved;
        try {
            // Resolve the resource on the client thread while the pack manager is stable.
            resolved = openTexture(path);
        } catch (IOException missingTexture) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<PixelColor> result = new CompletableFuture<>();
        decoder.execute(() -> {
            long started = System.nanoTime();
            // The worker owns the stream even if the job was cancelled before it ran.
            try (InputStream stream = resolved) {
                if (result.isDone()) {
                    return;
                }
                BufferedImage image = readImage(stream);
                result.complete(image == null || result.isCancelled() ? null : readTexture(image, path));
            } catch (IOException | RuntimeException invalidTexture) {
                result.complete(null);
            } catch (Error failure) {
                // Release variants waiting on this decode before the executor replaces the failed worker.
                result.completeExceptionally(failure);
                throw failure;
            }
            if (!result.isCancelled()) {
                paceBackgroundWork(started);
            }
        });
        return result;
    }

    private void paceBackgroundWork(long started) {
        long ended = System.nanoTime();
        long resume = ended + Math.min(MAX_BACKGROUND_PAUSE_NANOS, 2 * (ended - started));
        long remaining;
        while (!foreground && (remaining = resume - System.nanoTime()) > 0) {
            LockSupport.parkNanos(this, remaining);
        }
    }

    private InputStream openTexture(ResourceLocation path) throws IOException {
        return resources.getResource(path)
            .getInputStream();
    }

    private PixelColor readTexture(ResourceLocation path) {
        try (InputStream stream = openTexture(path)) {
            BufferedImage image = readImage(stream);
            return image == null ? null : readTexture(image, path);
        } catch (IOException missingTexture) {
            return null;
        }
    }

    private static BufferedImage readImage(InputStream stream) throws IOException {
        // Avoid ImageIO temporary files while scanning resource packs.
        try (MemoryCacheImageInputStream image = new MemoryCacheImageInputStream(stream)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(image);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(image, true, true);
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    private static PixelColor readTexture(BufferedImage image, ResourceLocation path) {
        long alpha = 0, red = 0, green = 0, blue = 0;
        boolean opaque = true;
        int width = image.getWidth();
        int height = image.getHeight();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = image.getRGB(x, y);
                int weight = argb >>> 24;
                alpha += weight;
                red += ColorMath.channel(argb, 0) * weight;
                green += ColorMath.channel(argb, 1) * weight;
                blue += ColorMath.channel(argb, 2) * weight;
                opaque &= weight == 255;
            }
        }
        if (alpha == 0) {
            return null;
        }
        int rgb = ColorMath.rgb((int) (red / alpha), (int) (green / alpha), (int) (blue / alpha));
        return new PixelColor(
            path,
            rgb,
            opaque,
            isLowContrast(image, rgb, alpha),
            TexturePattern.classify(image),
            TextureSignature.from(image));
    }

    static final class FaceTextures {

        private final List<CompletableFuture<PixelColor>> pixels;

        FaceTextures(List<CompletableFuture<PixelColor>> pixels) {
            this.pixels = pixels;
        }

        CompletableFuture<Void> whenReady() {
            return CompletableFuture.allOf(pixels.toArray(new CompletableFuture<?>[pixels.size()]));
        }

        Faces colors(int tint) {
            int red = 0, green = 0, blue = 0, count = 0;
            boolean opaque = true, uniform = true, lowContrast = true;
            boolean patterned = false;
            int outlinedSides = 0;
            ResourceLocation first = null;
            TextureSignature[] signatures = new TextureSignature[pixels.size()];
            for (int side = 0; side < pixels.size(); side++) {
                PixelColor pixel = pixels.get(side)
                    .join();
                if (pixel == null) {
                    opaque = false;
                    uniform = false;
                    continue;
                }
                ResourceLocation path = pixel.path;
                if (first == null) {
                    first = path;
                }
                uniform &= first.equals(path);
                opaque &= pixel.opaque;
                lowContrast &= pixel.lowContrast;
                signatures[side] = pixel.signature;
                patterned |= pixel.pattern != TexturePattern.SMOOTH;
                if (side >= FIRST_HORIZONTAL_SIDE && pixel.pattern == TexturePattern.OUTLINED) {
                    outlinedSides++;
                }
                int rgb = pixel.tint(tint);
                red += ColorMath.channel(rgb, 0);
                green += ColorMath.channel(rgb, 1);
                blue += ColorMath.channel(rgb, 2);
                count++;
            }
            TexturePattern pattern = outlinedSides == 4 ? TexturePattern.OUTLINED
                : patterned ? TexturePattern.PATTERNED : TexturePattern.SMOOTH;
            return count == 0 ? null
                : new Faces(
                    ColorMath.rgb(red / count, green / count, blue / count),
                    opaque,
                    uniform,
                    lowContrast,
                    pattern,
                    signatures);
        }
    }

    private static boolean isLowContrast(BufferedImage image, int averageRgb, long totalOpacity) {
        double[] average = ColorMath.lab(averageRgb);
        long contrastingOpacity = 0;
        long maxContrastingOpacity = totalOpacity / 16;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int argb = image.getRGB(x, y);
                int weight = argb >>> 24;
                if (weight != 0 && ColorMath.distance(ColorMath.lab(argb), average) > CONTRAST_DISTANCE_SQUARED) {
                    contrastingOpacity += weight;
                    if (contrastingOpacity > maxContrastingOpacity) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    static final class Faces {

        final int rgb;
        final boolean opaque;
        final boolean uniform;
        final boolean lowContrast;
        final TexturePattern pattern;
        final TextureSignature[] signatures;

        Faces(int rgb, boolean opaque, boolean uniform, boolean lowContrast, TexturePattern pattern,
            TextureSignature[] signatures) {
            this.rgb = rgb;
            this.opaque = opaque;
            this.uniform = uniform;
            this.lowContrast = lowContrast;
            this.pattern = pattern;
            this.signatures = signatures;
        }
    }

    private static final class PixelColor {

        final ResourceLocation path;
        final int rgb;
        final boolean opaque;
        final boolean lowContrast;
        final TexturePattern pattern;
        final TextureSignature signature;

        PixelColor(ResourceLocation path, int rgb, boolean opaque, boolean lowContrast, TexturePattern pattern,
            TextureSignature signature) {
            this.path = path;
            this.rgb = rgb;
            this.opaque = opaque;
            this.lowContrast = lowContrast;
            this.pattern = pattern;
            this.signature = signature;
        }

        int tint(int tint) {
            return ColorMath.rgb(
                ColorMath.channel(rgb, 0) * ColorMath.channel(tint, 0) / 255,
                ColorMath.channel(rgb, 1) * ColorMath.channel(tint, 1) / 255,
                ColorMath.channel(rgb, 2) * ColorMath.channel(tint, 2) / 255);
        }
    }
}
