package dev.railroadide.railroad.minecraft.region;

/**
 * Unpacks the heightmaps of a chunk, which hold the height of each of its 16 by 16 columns.
 */
public final class Heightmap {
    private Heightmap() {
    }

    /**
     * Unpacks 256 heights of 9 bits each, stored as 7 heights per long.
     *
     * @param longs the 37 longs of a heightmap
     * @return number of blocks from the bottom of the world up to and including the highest block of each column, or 0
     *         for an empty column; the column at X and Z is at index {@code x + z * 16}
     */
    public static int[] unpack(long[] longs) {
        int[] heights = new int[256];
        for (int index = 0; index < heights.length; index++) {
            long packed = longs[index / 7]; // which long its in
            int shift = (index % 7) * 9; // how far along to shift to get the 9 bits we want
            heights[index] = (int) ((packed >> shift) & 0x1FF); // get the 9 bits and mask out the rest
        }

        return heights;
    }
}
