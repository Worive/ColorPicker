package com.worive.colorpicker.client.color;

import java.awt.image.BufferedImage;

final class TextureSignature {

    private static final int SIZE = 16;
    private static final int EDGES_PER_DIRECTION = SIZE * (SIZE - 1);
    private static final double MIN_EDGE_CONTRAST = 0.02;
    private static final double ALONG_EDGE_WEIGHT = 0.75;
    private static final float NEIGHBOR_WEIGHT = 0.65f;
    private static final TextureSignature FLAT = new TextureSignature(new float[0]);

    private final float[] edges;

    private TextureSignature(float[] edges) {
        this.edges = edges;
    }

    static TextureSignature from(BufferedImage image) {
        // Compare one visible frame so an animation's blank opening cannot match a flat block.
        int width = image.getWidth(), height = TexturePattern.frameHeight(image);
        int frameTop = 0;
        while (frameTop + height < image.getHeight() && !hasVisiblePixels(image, frameTop, height)) {
            frameTop += height;
        }
        int[] cells = new int[SIZE * SIZE];
        for (int y = 0; y < SIZE; y++) {
            int top = frameTop + y * height / SIZE;
            int bottom = Math.max(top + 1, frameTop + (y + 1) * height / SIZE);
            for (int x = 0; x < SIZE; x++) {
                int left = x * width / SIZE;
                int right = Math.max(left + 1, (x + 1) * width / SIZE);
                cells[y * SIZE + x] = average(image, left, top, right, bottom);
            }
        }

        // Normalize edge strengths so the layout can match across palettes and contrast levels.
        float[] edges = new float[2 * EDGES_PER_DIRECTION];
        collectEdges(cells, edges, 0, 1, SIZE);
        collectEdges(cells, edges, EDGES_PER_DIRECTION, SIZE, 1);
        double strengthSquared = 0;
        for (float edge : edges) {
            strengthSquared += edge * edge;
        }
        if (strengthSquared == 0) {
            return FLAT;
        }
        double strength = Math.sqrt(strengthSquared);
        for (int i = 0; i < edges.length; i++) {
            edges[i] /= strength;
        }
        return new TextureSignature(edges);
    }

    private static boolean hasVisiblePixels(BufferedImage image, int top, int height) {
        for (int y = top; y < top + height; y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) >>> 24) != 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void collectEdges(int[] cells, float[] edges, int start, int across, int along) {
        for (int line = 0; line < SIZE - 1; line++) {
            for (int offset = 0; offset < SIZE; offset++) {
                int cell = line * across + offset * along;
                int before = line * across + ((offset + SIZE - 1) % SIZE) * along;
                int after = line * across + ((offset + 1) % SIZE) * along;
                // Coherent changes along a seam carry more weight than alternating pixel noise.
                double contrast = TexturePattern.contrast(cells[cell], cells[cell + across])
                    + ALONG_EDGE_WEIGHT * (TexturePattern.contrast(cells[before], cells[before + across])
                        + TexturePattern.contrast(cells[after], cells[after + across]));
                double strength = Math.abs(contrast) / (1 + 2 * ALONG_EDGE_WEIGHT);
                if (strength < MIN_EDGE_CONTRAST) {
                    continue;
                }

                // Spread each edge slightly so small shifts still overlap in the comparison.
                float weight = (float) (strength * strength);
                int index = start + line * SIZE + offset;
                edges[index] += weight;
                if (line > 0) {
                    edges[index - SIZE] += NEIGHBOR_WEIGHT * weight;
                }
                if (line < SIZE - 2) {
                    edges[index + SIZE] += NEIGHBOR_WEIGHT * weight;
                }
            }
        }
    }

    private static int average(BufferedImage image, int left, int top, int right, int bottom) {
        long alpha = 0, red = 0, green = 0, blue = 0;
        for (int y = top; y < bottom; y++) {
            for (int x = left; x < right; x++) {
                int pixel = image.getRGB(x, y);
                int weight = pixel >>> 24;
                alpha += weight;
                red += ColorMath.channel(pixel, 0) * weight;
                green += ColorMath.channel(pixel, 1) * weight;
                blue += ColorMath.channel(pixel, 2) * weight;
            }
        }
        if (alpha == 0) {
            return 0;
        }
        int opacity = (int) (alpha / ((long) (right - left) * (bottom - top)));
        return (opacity << 24) | ColorMath.rgb((int) (red / alpha), (int) (green / alpha), (int) (blue / alpha));
    }

    private double distanceTo(TextureSignature other) {
        if (this == other) {
            return 0;
        }
        if (other == null || this == FLAT || other == FLAT) {
            return 1;
        }
        // Half the squared distance is cosine distance for unit vectors and gives exact ties for identical layouts.
        double distanceSquared = 0;
        for (int i = 0; i < edges.length; i++) {
            double difference = edges[i] - other.edges[i];
            distanceSquared += difference * difference;
        }
        return distanceSquared / 2;
    }

    static double distance(TextureSignature[] source, TextureSignature[] candidate) {
        double distance = 0, previousDistance = 0;
        int faces = 0;
        TextureSignature previousSource = null, previousCandidate = null;
        for (int side = 0; side < source.length; side++) {
            TextureSignature first = source[side], second = candidate[side];
            if (first != null || second != null) {
                if (first != previousSource || second != previousCandidate) {
                    previousDistance = first == null ? 1 : first.distanceTo(second);
                    previousSource = first;
                    previousCandidate = second;
                }
                distance += previousDistance;
                faces++;
            }
        }
        return faces == 0 ? 1 : distance / faces;
    }
}
