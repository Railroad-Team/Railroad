package dev.railroadide.railroad.minecraft.region;

import org.jspecify.annotations.Nullable;

/**
 * Unpacks the heightmaps of a chunk, which hold the height of each of its 16 by 16 columns.
 * <p>
 * The heights are packed into longs with as many bits as the height of the world needs, and a height is never split
 * between two longs. The usual world of 384 blocks needs 9 bits, which fits 7 heights into each of 37 longs.
 */
public final class Heightmap {
    private static final int COLUMN_COUNT = SectionBlocks.SIZE * SectionBlocks.SIZE;

    private Heightmap() {
    }

    /**
     * Unpacks the height of each column. The number of bits is found from the number of longs, which only works for
     * worlds up to 1023 blocks high, because 11 and 12 bits both need 52 longs.
     *
     * @param longs packed heightmap
     * @return number of blocks from the bottom of the world up to and including the highest block of each column, or 0
     *         for an empty column; the column at X and Z is at index {@code x + z * 16}. Null if the number of longs
     *         does
     *         not belong to a supported heightmap
     */
    public static int @Nullable [] unpack(long[] longs) {
        if (longs.length == 0)
            return null;

        int heightsPerLong = Math.ceilDiv(COLUMN_COUNT, longs.length);
        int bits = Long.SIZE / heightsPerLong;
        if (bits < 1 || bits > 10 || longs.length != Math.ceilDiv(COLUMN_COUNT, heightsPerLong))
            return null;

        int[] heights = new int[COLUMN_COUNT];
        for (int index = 0; index < heights.length; index++) {
            long packed = longs[index / heightsPerLong]; // which long its in
            int shift = (index % heightsPerLong) * bits; // how far along to shift to get the bits we want
            heights[index] = (int) ((packed >> shift) & ((1 << bits) - 1)); // mask out the rest
        }

        return heights;
    }
}
