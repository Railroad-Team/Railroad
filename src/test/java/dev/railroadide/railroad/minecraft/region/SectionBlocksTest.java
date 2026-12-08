package dev.railroadide.railroad.minecraft.region;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.ListTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.LongArrayTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

public class SectionBlocksTest {
    @Test
    public void usesTheOnlyPaletteEntryWhenThereIsNoData() {
        CompoundTag section = section(Map.of("palette", palette(1)));
        assertEquals("block0", SectionBlocks.find(section, 0, 0, 0));
        assertEquals("block0", SectionBlocks.find(section, 15, 15, 15));
    }

    @Test
    public void goesThroughXThenZThenY() {
        long[] longs = new long[256];
        longs[0] = 1L << 4;
        longs[1] = 2;
        longs[16] = 3;
        longs[255] = 15L << 60;
        CompoundTag section = section(Map.of("palette", palette(16), "data", new LongArrayTag(longs)));
        assertEquals("block0", SectionBlocks.find(section, 0, 0, 0));
        assertEquals("block1", SectionBlocks.find(section, 1, 0, 0));
        assertEquals("block2", SectionBlocks.find(section, 0, 0, 1));
        assertEquals("block3", SectionBlocks.find(section, 0, 1, 0));
        assertEquals("block15", SectionBlocks.find(section, 15, 15, 15));
    }

    @Test
    public void findsEveryBlockForEachNumberOfBits() {
        for (int paletteSize : new int[]{2, 16, 17, 32, 33, 64, 65, 300}) {
            int bits = 4;
            while (1 << bits < paletteSize) {
                bits++;
            }

            int perLong = 64 / bits;
            long[] longs = new long[Math.ceilDiv(4096, perLong)];
            for (int index = 0; index < 4096; index++) {
                longs[index / perLong] |= (long) (index % paletteSize) << index % perLong * bits;
            }

            CompoundTag section = section(Map.of("palette", palette(paletteSize), "data", new LongArrayTag(longs)));
            for (int index = 0; index < 4096; index++) {
                assertEquals("block" + index % paletteSize,
                    SectionBlocks.find(section, index % 16, index / 256, index / 16 % 16));
            }
        }
    }

    @Test
    public void findsEveryBiomeInCubesOfFourBlocks() {
        for (int paletteSize : new int[]{1, 2, 3, 4, 5, 9}) {
            int bits = 1;
            while (1 << bits < paletteSize) {
                bits++;
            }

            int perLong = 64 / bits;
            long[] longs = new long[Math.ceilDiv(64, perLong)];
            for (int index = 0; index < 64; index++) {
                longs[index / perLong] |= (long) (index % paletteSize) << index % perLong * bits;
            }

            List<NbtTag> palette = IntStream.range(0, paletteSize)
                .<NbtTag>mapToObj(index -> new StringTag("biome" + index)).toList();
            Map<String, NbtTag> biomes = paletteSize == 1
                ? Map.of("palette", new ListTag((byte) 8, palette))
                : Map.of("palette", new ListTag((byte) 8, palette), "data", new LongArrayTag(longs));
            var section = new CompoundTag(Map.of("biomes", new CompoundTag(biomes)));
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    for (int z = 0; z < 16; z++) {
                        int index = x / 4 + z / 4 * 4 + y / 4 * 16;
                        assertEquals("biome" + index % paletteSize, SectionBlocks.findBiome(section, x, y, z));
                    }
                }
            }
        }
    }

    @Test
    public void listsEachBlockInThePaletteOnce() {
        var palette = new ListTag((byte) 10, List.of(
            new CompoundTag(Map.of("Name", new StringTag("stairs"), "Properties", new CompoundTag(Map.of()))),
            new CompoundTag(Map.of("Name", new StringTag("stairs"))),
            new CompoundTag(Map.of("Name", new StringTag("stone")))));
        assertEquals(Set.of("stairs", "stone"), SectionBlocks.list(section(Map.of("palette", palette))));
    }

    @Test
    public void findsNothingInASectionWithoutBlocksOrBiomes() {
        assertNull(SectionBlocks.find(new CompoundTag(Map.of()), 0, 0, 0));
        assertNull(SectionBlocks.find(section(Map.of()), 0, 0, 0));
        assertNull(SectionBlocks.findBiome(section(Map.of()), 0, 0, 0));
        assertEquals(Set.of(), SectionBlocks.list(new CompoundTag(Map.of())));
        assertEquals(Set.of(), SectionBlocks.list(section(Map.of())));
    }

    private static CompoundTag section(Map<String, NbtTag> blockStates) {
        return new CompoundTag(Map.of("block_states", new CompoundTag(blockStates)));
    }

    private static ListTag palette(int size) {
        List<NbtTag> blocks = IntStream.range(0, size)
            .<NbtTag>mapToObj(index -> new CompoundTag(Map.of("Name", new StringTag("block" + index)))).toList();
        return new ListTag((byte) 10, blocks);
    }
}
