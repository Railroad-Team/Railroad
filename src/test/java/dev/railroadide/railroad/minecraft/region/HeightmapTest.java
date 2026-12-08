package dev.railroadide.railroad.minecraft.region;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

public class HeightmapTest {
    @Test
    public void unpacksSevenHeightsPerLong() {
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
}
