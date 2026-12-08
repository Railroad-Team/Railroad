package dev.railroadide.railroad.minecraft.region;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Looks up blocks in a chunk section, which is a cube of 16 by 16 by 16 blocks.
 * <p>
 * A section lists its different blocks in a palette. Its data then holds one palette index per block, packed into longs
 * with as many bits as the largest index needs, but at least 4. An index is never split between two longs.
 */
public final class SectionBlocks {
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

        int paletteIndex = 0;
        if (entries.get("data") instanceof LongArrayTag(long[] longs)) {
            // how many bits the biggest palette index needs
            int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
            int blocksPerLong = 64 / bits;
            int index = x + z * 16 + y * 256;

            long packed = longs[index / blocksPerLong];
            int shift = (index % blocksPerLong) * bits;
            paletteIndex = (int) ((packed >> shift) & ((1 << bits) - 1)); // mask to get only the bits we want
        }

        return palette.get(paletteIndex) instanceof CompoundTag(Map<String, NbtTag> entries1)
            && entries1.get("Name") instanceof StringTag(String name) ? name : null;
    }
}
