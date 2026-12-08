package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.region.Heightmap;
import dev.railroadide.railroad.minecraft.region.RegionChunk;
import dev.railroadide.railroad.minecraft.region.RegionFile;
import dev.railroadide.railroad.minecraft.region.SectionBlocks;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;

/**
 * Draws the chunks of a region as seen from above, one pixel per block. Land is lit from the north to show its slopes,
 * and water gets darker with its depth.
 */
public final class ChunkMap {
    private static final int MAP_SIZE = RegionFile.REGION_WIDTH * SectionBlocks.SIZE;

    private final int[][] mapHeights = new int[MAP_SIZE][MAP_SIZE];
    private final BlockIcons icons;

    /**
     * Creates an empty map of one region.
     *
     * @param icons provides the colors of the blocks
     */
    public ChunkMap(BlockIcons icons) {
        this.icons = icons;
    }

    /**
     * Draws a chunk. The shading of its northern edge depends on the chunk to the north, so that one must be drawn
     * first. The chunks of a {@link RegionFile} are already in that order.
     *
     * @param regionChunk chunk to draw, which gives its position in the region
     * @param root parsed NBT of the chunk
     * @return picture of 16 by 16 pixels, or null if the terrain of the chunk is not finished
     */
    public @Nullable Image draw(RegionChunk regionChunk, NbtTag root) {
        if (!(root.children().get("") instanceof CompoundTag(Map<String, NbtTag> chunk))
            || !(chunk.get("yPos") instanceof IntTag(int lowestSection))
            || !(chunk.get("sections") instanceof ListTag sections)
            || !(chunk.get("Heightmaps") instanceof CompoundTag(Map<String, NbtTag> heightmap))
            || !(heightmap.get("WORLD_SURFACE") instanceof LongArrayTag(long[] longs)))
            return null;

        int[] heights = Heightmap.unpack(longs);
        if (heights == null)
            return null;

        Map<Integer, CompoundTag> sectionsByY = new HashMap<>();
        for (NbtTag tag : sections.entries()) {
            if (tag instanceof CompoundTag section && section.entries().get("Y") instanceof ByteTag(byte position)) {
                sectionsByY.put((int) position, section);
            }
        }

        int[] floors = heightmap.get("OCEAN_FLOOR") instanceof LongArrayTag(long[] floorLongs)
            ? Heightmap.unpack(floorLongs)
            : null;

        var image = new WritableImage(SectionBlocks.SIZE, SectionBlocks.SIZE);
        for (int x = 0; x < SectionBlocks.SIZE; x++) {
            for (int z = 0; z < SectionBlocks.SIZE; z++) {
                int height = heights[x + z * SectionBlocks.SIZE];
                int mapX = regionChunk.localX() * SectionBlocks.SIZE + x;
                int mapZ = regionChunk.localZ() * SectionBlocks.SIZE + z;
                mapHeights[mapX][mapZ] = height;

                int y = lowestSection * SectionBlocks.SIZE + height - 1;
                CompoundTag section = sectionsByY.get(Math.floorDiv(y, SectionBlocks.SIZE));
                if (section == null)
                    continue;

                int sectionY = Math.floorMod(y, SectionBlocks.SIZE);
                String block = SectionBlocks.find(section, x, sectionY, z);
                String biome = SectionBlocks.findBiome(section, x, sectionY, z);
                Color color = block == null ? null : icons.findColor(block, biome == null ? "minecraft:plains" : biome);
                if (color == null) {
                    color = Color.GRAY;
                }

                int north = mapZ == 0 ? 0 : mapHeights[mapX][mapZ - 1];
                if (floors != null && "minecraft:water".equals(block)) {
                    color = shadeWater(color, height - floors[x + z * SectionBlocks.SIZE]);
                } else {
                    color = shade(color, height, north);
                }

                image.getPixelWriter().setColor(x, z, color);
            }
        }

        return image;
    }

    private static Color shade(Color color, int height, int north) {
        if (north == 0 || height == north)
            return color;

        return color.deriveColor(0, 1, height > north ? 1.2 : 0.8, 1);
    }

    private static Color shadeWater(Color color, int depth) {
        return color.deriveColor(0, 1, Math.max(0.5, 1.2 - depth * 0.03), 1);
    }
}
