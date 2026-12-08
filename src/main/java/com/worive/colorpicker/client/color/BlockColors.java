package com.worive.colorpicker.client.color;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import net.minecraft.block.Block;
import net.minecraft.block.BlockFalling;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBed;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemDoor;
import net.minecraft.item.ItemReed;
import net.minecraft.item.ItemStack;
import net.minecraft.world.IBlockAccess;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class BlockColors implements IResourceManagerReloadListener {

    public static final int FULL = 1;
    public static final int SOLID = 2;
    public static final int OPAQUE = 4;
    public static final int SAME_TEXTURE = 8;
    public static final int NO_TILE_ENTITIES = 16;
    public static final int LOW_CONTRAST = 32;
    public static final int NO_FALLING = 64;
    public static final int HAS_RECIPE = 1024;
    public static final int BLOCK_FILTERS = FULL | SOLID
        | OPAQUE
        | SAME_TEXTURE
        | NO_TILE_ENTITIES
        | LOW_CONTRAST
        | NO_FALLING
        | HAS_RECIPE;
    public static final int ALL_FILTERS = BLOCK_FILTERS | TexturePattern.FILTERS;
    private static final int EXCLUSION_SHIFT = 16;
    private static final Logger LOG = LogManager.getLogger("ColorPicker");
    // Forge 1.7.10 sends net.minecraft loggers to latest.log.
    private static final Logger INDEX_LOG = LogManager.getLogger("net.minecraft.ColorPicker");
    private static final Comparator<Entry> ENTRY_ORDER = Comparator.comparing((Entry entry) -> entry.id)
        .thenComparingInt(entry -> entry.stack.getItemDamage())
        .thenComparingInt(entry -> entry.indexOrder);
    private static final Comparator<Match> MATCH_ORDER = Comparator
        .comparingDouble((Match match) -> match.patternDistance)
        .thenComparingDouble(match -> match.distance)
        .thenComparing(match -> match.entry, ENTRY_ORDER);
    private static final int PENDING_VARIANT_LIMIT = 64;
    private static final long INDEX_PROGRESS_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(15);

    private final Map<Item, List<Entry>> byItem = new IdentityHashMap<>();
    private final TextureColors textures = new TextureColors();
    private final BlockShapes shapes = new BlockShapes();
    private final List<Entry> entries = new ArrayList<>();
    private final Executor assembler = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ColorPicker variant assembler");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private Queue<CompletableFuture<Entry>> completed = new ConcurrentLinkedQueue<>();
    private int pending;
    private int nextVariantOrder;
    private Iterator<?> items;
    private Iterator<ItemStack> variants = Collections.emptyIterator();
    private Item indexingItem;
    private Block indexingBlock;
    private boolean indexed;
    private long indexingStarted;
    private long nextIndexProgress;
    private long revision;
    private PatternSearch patternSearch;
    private RecipeOutputs recipeOutputs;

    @Override
    public void onResourceManagerReload(IResourceManager manager) {
        resetEntries();
        textures.reload(manager);
    }

    /** Invalidates world-dependent variants and keeps decoded textures from the active resource pack. */
    public void resetWorldIndex() {
        resetEntries();
        recipeOutputs = null;
        textures.setForeground(false);
        textures.cancelPending();
    }

    public void paceIndex() {
        textures.setForeground(false);
    }

    private void resetEntries() {
        revision++;
        indexed = false;
        items = null;
        variants = Collections.emptyIterator();
        indexingItem = null;
        indexingBlock = null;
        entries.clear();
        // Old workers can finish safely without publishing results into the replacement index.
        completed = new ConcurrentLinkedQueue<>();
        pending = 0;
        nextVariantOrder = 0;
        byItem.clear();
        patternSearch = null;
    }

    public long revision() {
        return revision;
    }

    public boolean isIndexed() {
        return indexed;
    }

    public boolean isSearchComplete(Sample reference) {
        return indexed && (reference == null || (patternSearch != null && patternSearch.matches(reference)
            && patternSearch.scores.size() == entries.size()));
    }

    /** Advances visible searches within a shared client-thread budget. Pass null for color searches alone. */
    public void advanceIndex(long budgetNanos, Sample reference) {
        textures.setForeground(true);
        processIndex(budgetNanos, reference);
    }

    public void warmIndex(long budgetNanos) {
        textures.setForeground(false);
        processIndex(budgetNanos, null);
    }

    private void processIndex(long budgetNanos, Sample reference) {
        boolean comparePatterns = reference != null && reference.hasPattern();
        if (comparePatterns) {
            if (patternSearch == null || !patternSearch.matches(reference)) {
                patternSearch = new PatternSearch(reference);
            }
        }
        if (isSearchComplete(reference)) {
            return;
        }
        if (!indexed && items == null) {
            indexingStarted = System.nanoTime();
            nextIndexProgress = indexingStarted + INDEX_PROGRESS_INTERVAL_NANOS;
            items = Item.itemRegistry.iterator();
            INDEX_LOG.info("[ColorPicker] Started indexing block colors and texture patterns");
        }
        int oldEntries = entries.size();
        int oldScores = comparePatterns ? patternSearch.scores.size() : 0;
        boolean wasIndexed = indexed;
        long start = System.nanoTime();
        do {
            boolean worked = comparePatterns && patternSearch.advance();
            if (!indexed && (!worked || System.nanoTime() - start < budgetNanos)) {
                worked |= indexNext();
            }
            if (!worked) {
                break;
            }
        } while (System.nanoTime() - start < budgetNanos);
        if (oldEntries != entries.size() || wasIndexed != indexed
            || (comparePatterns && oldScores != patternSearch.scores.size())) {
            revision++;
        }
        if (!indexed && start - nextIndexProgress >= 0) {
            INDEX_LOG.info(
                "[ColorPicker] Still indexing block colors and texture patterns after {} s ({} variants ready, {} queued)",
                TimeUnit.NANOSECONDS.toSeconds(start - indexingStarted),
                entries.size(),
                pending);
            nextIndexProgress = start + INDEX_PROGRESS_INTERVAL_NANOS;
        }
    }

    public static int withExclusions(int required, int excluded) {
        return required | ((excluded & BLOCK_FILTERS) << EXCLUSION_SHIFT);
    }

    List<Entry> closest(double[] lab, int filter, int limit) {
        return closest(lab, filter, limit, Double.POSITIVE_INFINITY, null, Double.POSITIVE_INFINITY);
    }

    /**
     * Returns matches among the variants discovered so far within the squared Oklab tolerance.
     * A block sample filters by mean face pattern distance and ranks by pattern before color.
     * Pattern distance ranges from zero (identical layout) to one. Pass a null sample to rank by color alone.
     * The recipe filter checks crafting, smelting, and outputs exposed by NEI's recipe catalog.
     */
    public List<Entry> closest(int rgb, int filter, int limit, double maxDistanceSquared, Sample reference,
        double maxPatternDistance) {
        return closest(ColorMath.lab(rgb), filter, limit, maxDistanceSquared, reference, maxPatternDistance);
    }

    private List<Entry> closest(double[] lab, int filter, int limit, double maxDistanceSquared, Sample reference,
        double maxPatternDistance) {
        int available = entries.size();
        if (reference != null) {
            if (patternSearch == null || !patternSearch.matches(reference)) {
                return Collections.emptyList();
            }
            available = patternSearch.scores.size();
        }
        int excluded = filter >>> EXCLUSION_SHIFT;
        int required = filter & ALL_FILTERS;
        boolean checkRecipe = ((required | excluded) & HAS_RECIPE) != 0;
        boolean requireRecipe = (required & HAS_RECIPE) != 0;
        int requiredFlags = required & ~HAS_RECIPE;
        int excludedFlags = excluded & ~HAS_RECIPE;
        PriorityQueue<Match> nearest = new PriorityQueue<>(limit, MATCH_ORDER.reversed());
        for (int i = 0; i < available; i++) {
            Entry entry = entries.get(i);
            if ((entry.flags & requiredFlags) != requiredFlags || (entry.flags & excludedFlags) != 0) {
                continue;
            }
            double distance = ColorMath.distance(entry.lab, lab);
            if (distance > maxDistanceSquared) {
                continue;
            }
            double patternDistance = reference == null ? 0 : patternSearch.scores.get(i);
            if (patternDistance > maxPatternDistance) {
                continue;
            }
            if (nearest.size() == limit) {
                Match worst = nearest.peek();
                if (patternDistance > worst.patternDistance
                    || (patternDistance == worst.patternDistance && distance > worst.distance)) {
                    continue;
                }
            }
            if (checkRecipe && hasRecipe(entry.stack) != requireRecipe) {
                continue;
            }
            nearest.add(new Match(entry, distance, patternDistance));
            if (nearest.size() > limit) {
                nearest.remove();
            }
        }
        List<Entry> result = new ArrayList<>(nearest.size());
        while (!nearest.isEmpty()) {
            result.add(nearest.remove().entry);
        }
        Collections.reverse(result);
        return result;
    }

    private boolean hasRecipe(ItemStack stack) {
        if (recipeOutputs == null) {
            recipeOutputs = new RecipeOutputs();
        }
        return recipeOutputs.contains(stack);
    }

    /** Samples a block or item texture, returning null when no color can be read. */
    public Sample sample(ItemStack stack) {
        Entry block = sampleBlock(stack);
        if (block != null) {
            return new Sample(block.rgb, block.signatures);
        }
        Integer rgb = textures.sampleItem(stack);
        return rgb == null ? null : new Sample(rgb, null);
    }

    Entry sampleBlock(ItemStack stack) {
        Item item = stack.getItem();
        List<Entry> variants = byItem.get(item);
        if (variants != null) {
            ItemStack sample = single(stack);
            for (Entry variant : variants) {
                if (ItemStack.areItemStacksEqual(variant.stack, sample)) {
                    return variant;
                }
            }
        }
        Block block = blockFor(item);
        if (block != null && block != Blocks.air) {
            Entry sampled = readBlock(single(stack), block, item.getMetadata(stack.getItemDamage()));
            if (sampled != null) {
                byItem.computeIfAbsent(item, ignored -> new ArrayList<>())
                    .add(sampled);
            }
            return sampled;
        }
        return null;
    }

    /** Samples the placed block's face textures, returning null when none can be read. */
    public Sample sample(IBlockAccess world, int x, int y, int z) {
        Block block = world.getBlock(x, y, z);
        int tint = block.colorMultiplier(world, x, y, z);
        TextureColors.Faces faces = null;
        try {
            faces = textures.worldFaces(block, world, x, y, z, tint);
        } catch (RuntimeException failure) {
            LOG.debug("Could not sample world textures for {}", Block.blockRegistry.getNameForObject(block), failure);
        }
        if (faces == null) {
            faces = textures.faces(block, world.getBlockMetadata(x, y, z), tint);
        }
        return faces == null ? null : new Sample(faces.rgb, faces.signatures);
    }

    private boolean indexNext() {
        CompletableFuture<Entry> next = completed.poll();
        if (next != null) {
            pending--;
            try {
                Entry entry = next.join();
                if (entry != null) {
                    entries.add(entry);
                    byItem.computeIfAbsent(entry.stack.getItem(), item -> new ArrayList<>())
                        .add(entry);
                }
            } catch (RuntimeException failure) {
                LOG.debug("Could not finish an indexed block variant", failure);
            }
            return true;
        }
        if (pending >= PENDING_VARIANT_LIMIT) {
            return false;
        }
        if (variants.hasNext()) {
            ItemStack variant = variants.next();
            if (variant != null && variant.getItem() == indexingItem) {
                try {
                    submitVariant(single(variant));
                } catch (RuntimeException failure) {
                    LOG.debug("Could not sample {}", Item.itemRegistry.getNameForObject(indexingItem), failure);
                }
            }
            return true;
        }
        if (!items.hasNext()) {
            if (pending != 0) {
                return false;
            }
            indexed = true;
            items = null;
            variants = Collections.emptyIterator();
            indexingItem = null;
            indexingBlock = null;
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - indexingStarted);
            INDEX_LOG.info(
                "[ColorPicker] Indexed {} block variants for color and texture patterns in {} ms",
                entries.size(),
                elapsedMillis);
            return false;
        }
        indexingItem = (Item) items.next();
        indexingBlock = blockFor(indexingItem);
        if (indexingBlock == null || indexingBlock == Blocks.air) {
            return true;
        }
        List<ItemStack> stacks = new ArrayList<>();
        try {
            for (CreativeTabs tab : indexingItem.getCreativeTabs()) {
                if (tab != null) {
                    indexingItem.getSubItems(indexingItem, tab, stacks);
                    if (stacks.isEmpty()) {
                        stacks.add(new ItemStack(indexingItem));
                    }
                    break;
                }
            }
        } catch (RuntimeException failure) {
            LOG.debug("Could not enumerate {}", Item.itemRegistry.getNameForObject(indexingItem), failure);
        }
        variants = stacks.iterator();
        return true;
    }

    private void submitVariant(ItemStack stack) {
        int metadata = indexingItem.getMetadata(stack.getItemDamage());
        int tint = indexingBlock.getRenderColor(metadata);
        int flags = blockFlags(indexingBlock, metadata);
        String id = Item.itemRegistry.getNameForObject(indexingItem);
        int order = nextVariantOrder++;
        TextureColors.FaceTextures faces = textures.faceTextures(indexingBlock, metadata, true);
        Queue<CompletableFuture<Entry>> results = completed;
        pending++;
        CompletableFuture<Entry> job = faces.whenReady()
            .thenApplyAsync(ignored -> finishVariant(stack, id, flags, order, faces.colors(tint)), assembler);
        job.whenComplete((entry, failure) -> results.add(job));
    }

    private static Block blockFor(Item item) {
        if (item instanceof ItemBlock) {
            return Block.getBlockFromItem(item);
        }
        if (item instanceof ItemReed || item instanceof ItemBed || item instanceof ItemDoor) {
            return Block.getBlockFromName(Item.itemRegistry.getNameForObject(item));
        }
        return null;
    }

    private static ItemStack single(ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.stackSize = 1;
        return copy;
    }

    private Entry readBlock(ItemStack stack, Block block, int metadata) {
        TextureColors.Faces faces = textures.faces(block, metadata, block.getRenderColor(metadata));
        return faces == null ? null
            : finishVariant(
                stack,
                Item.itemRegistry.getNameForObject(stack.getItem()),
                blockFlags(block, metadata),
                0,
                faces);
    }

    private int blockFlags(Block block, int metadata) {
        int flags = 0;
        if (BlockShapes.hasCollision(block)) {
            flags |= SOLID;
        }
        if (shapes.fillsCube(block, metadata)) {
            flags |= FULL;
        }
        if (block.getRenderBlockPass() == 0) {
            flags |= OPAQUE;
        }
        if (!block.hasTileEntity(metadata)) {
            flags |= NO_TILE_ENTITIES;
        }
        if (!(block instanceof BlockFalling)) {
            flags |= NO_FALLING;
        }
        return flags;
    }

    private static Entry finishVariant(ItemStack stack, String id, int flags, int order, TextureColors.Faces faces) {
        if (faces == null) {
            return null;
        }
        if (!faces.opaque) {
            flags &= ~OPAQUE;
        }
        if (faces.uniform) {
            flags |= SAME_TEXTURE;
        }
        if (faces.lowContrast) {
            flags |= LOW_CONTRAST;
        }
        return new Entry(stack, id, faces.rgb, flags | faces.pattern.bit, order, faces.signatures);
    }

    private final class PatternSearch {

        private final Sample reference;
        private final List<Double> scores = new ArrayList<>();

        PatternSearch(Sample reference) {
            this.reference = reference;
        }

        boolean matches(Sample sample) {
            return sample == reference || Arrays.equals(reference.signatures, sample.signatures);
        }

        boolean advance() {
            int next = scores.size();
            if (next == entries.size()) {
                return false;
            }
            scores.add(TextureSignature.distance(reference.signatures, entries.get(next).signatures));
            return true;
        }
    }

    public static final class Sample {

        public final int rgb;
        private final TextureSignature[] signatures;

        private Sample(int rgb, TextureSignature[] signatures) {
            this.rgb = rgb;
            this.signatures = signatures;
        }

        public boolean hasPattern() {
            return signatures != null;
        }
    }

    public static final class Entry {

        /** Cached stack template. Copy it before modifying it. */
        public final ItemStack stack;
        public final int rgb;
        private final String id;
        private final int flags;
        private final int indexOrder;
        private final TextureSignature[] signatures;
        final double[] lab;

        Entry(ItemStack stack, String id, int rgb, int flags, int indexOrder, TextureSignature[] signatures) {
            this.stack = stack;
            this.rgb = rgb;
            this.id = id;
            this.flags = flags;
            this.indexOrder = indexOrder;
            this.signatures = signatures;
            this.lab = ColorMath.lab(rgb);
        }
    }

    private static final class Match {

        final Entry entry;
        final double distance;
        final double patternDistance;

        Match(Entry entry, double distance, double patternDistance) {
            this.entry = entry;
            this.distance = distance;
            this.patternDistance = patternDistance;
        }
    }
}
