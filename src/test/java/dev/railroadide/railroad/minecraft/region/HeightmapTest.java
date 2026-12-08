package dev.railroadide.railroad.minecraft.region;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class HeightmapTest {
    @Test
    public void unpacksSevenHeightsPerLongInTheUsualWorld() {
        long[] longs = new long[37];
        longs[0] = 1 | 2 << 9 | 511L << 54;
        longs[1] = 384;
        longs[36] = 5L << 27;

        int[] expected = new int[256];
        expected[0] = 1;
        expected[1] = 2;
        expected[6] = 511;
        expected[7] = 384;
        expected[255] = 5;
        assertArrayEquals(expected, Heightmap.unpack(longs));
    }

    @Test
    public void supportsLowerAndHigherWorlds() {
        for (int bits = 5; bits <= 10; bits++) {
            int perLong = 64 / bits;
            int[] heights = new int[256];
            long[] longs = new long[Math.ceilDiv(256, perLong)];
            for (int index = 0; index < heights.length; index++) {
                heights[index] = ((1 << bits) - 1 - index) & ((1 << bits) - 1);
                longs[index / perLong] |= (long) heights[index] << index % perLong * bits;
            }

            assertArrayEquals(heights, Heightmap.unpack(longs), bits + " bits");
        }
    }

    @Test
    public void rejectsSizesThatDoNotBelongToOneKindOfHeightmap() {
        for (int length : new int[]{0, 1, 36, 38, 52, 256}) {
            assertNull(Heightmap.unpack(new long[length]), length + " longs");
        }
    }
}
