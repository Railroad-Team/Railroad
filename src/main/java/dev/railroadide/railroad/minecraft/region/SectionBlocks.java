package dev.railroadide.railroad.minecraft.region;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.ListTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.LongArrayTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Looks up blocks and biomes in a chunk section, which is a cube of 16 by 16 by 16 blocks.
 * <p>
 * A section lists its different blocks in a palette. Its data then holds one palette index per block, packed into longs
 * with as many bits as the largest index needs, but at least 4. An index is never split between two longs. Biomes are
 * stored in the same way, but can use a single bit.
 */
public final class SectionBlocks {
    /**
     * Number of blocks along each side of a section, and so along each side of a chunk seen from above.
     */
    public static final int SIZE = 16;

    private static final int BIOME_SIZE = 4;
    private static final int BIOMES_PER_SIDE = SIZE / BIOME_SIZE;

    private SectionBlocks() {
    }

    /**
     * Finds the block at a position within a section.
     *
     * @param section section from the {@code sections} of a chunk
     * @param x X position within the section, from 0 to 15
     * @param y Y position within the section, from 0 to 15
     * @param z Z position within the section, from 0 to 15
     * @return block ID, such as {@code minecraft:stone}, or null if the section has no blocks
     */
    public static @Nullable String find(CompoundTag section, int x, int y, int z) {
        if (!(section.entries().get("block_states") instanceof CompoundTag(Map<String, NbtTag> entries))
            || !(entries.get("palette") instanceof ListTag palette))
            return null;

        int paletteIndex = findPaletteIndex(entries, palette.size(), 4, index(x, y, z, SIZE));
        return palette.get(paletteIndex) instanceof CompoundTag(Map<String, NbtTag> block)
            && block.get("Name") instanceof StringTag(String name) ? name : null;
    }

    /**
     * Finds the biome at a position within a section. Each biome covers a cube of 4 by 4 by 4 blocks.
     *
     * @param section section from the {@code sections} of a chunk
     * @param x X position within the section, from 0 to 15
     * @param y Y position within the section, from 0 to 15
     * @param z Z position within the section, from 0 to 15
     * @return biome ID, such as {@code minecraft:plains}, or null if the section has no biomes
     */
    public static @Nullable String findBiome(CompoundTag section, int x, int y, int z) {
        if (!(section.entries().get("biomes") instanceof CompoundTag(Map<String, NbtTag> entries))
            || !(entries.get("palette") instanceof ListTag palette))
            return null;

        int paletteIndex = findPaletteIndex(entries, palette.size(), 1,
            index(x / BIOME_SIZE, y / BIOME_SIZE, z / BIOME_SIZE, BIOMES_PER_SIDE));
        return palette.get(paletteIndex) instanceof StringTag(String name) ? name : null;
    }

    /**
     * Lists the different blocks in a section. This only reads the palette, so it is much faster than looking at every
     * position.
     *
     * @param section section from the {@code sections} of a chunk
     * @return block IDs, such as {@code minecraft:stone}, or an empty set if the section has no blocks
     */
    public static Set<String> list(CompoundTag section) {
        Set<String> blocks = new HashSet<>();
        if (section.entries().get("block_states") instanceof CompoundTag(Map<String, NbtTag> entries)
            && entries.get("palette") instanceof ListTag palette) {
            for (NbtTag tag : palette.entries()) {
                if (tag instanceof CompoundTag(Map<String, NbtTag> block)
                    && block.get("Name") instanceof StringTag(String name)) {
                    blocks.add(name);
                }
            }
        }

        return blocks;
    }

    private static int index(int x, int y, int z, int size) {
        return x + z * size + y * size * size;
    }

    private static int findPaletteIndex(Map<String, NbtTag> entries, int paletteSize, int minimumBits, int index) {
        if (!(entries.get("data") instanceof LongArrayTag(long[] longs)))
            return 0;

        // how many bits the biggest palette index needs
        int bits = Math.max(minimumBits, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        int valuesPerLong = 64 / bits;
        long packed = longs[index / valuesPerLong];
        int shift = (index % valuesPerLong) * bits;
        return (int) ((packed >> shift) & ((1 << bits) - 1)); // mask to get only the bits we want
    }
}
