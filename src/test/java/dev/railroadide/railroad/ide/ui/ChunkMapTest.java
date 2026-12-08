package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.region.RegionChunk;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class ChunkMapTest {
    private static final Map<String, Color> COLORS = Map.of(
        "minecraft:stone", Color.gray(0.4),
        "minecraft:dirt", Color.gray(0.6),
        "minecraft:water", Color.gray(0.5));
    private static final Map<String, Color> BIOMES = Map.of(
        "minecraft:plains", Color.gray(0.3),
        "minecraft:savanna", Color.gray(0.7));

    @TempDir
    public Path tempDirectory;
    private BlockIcons icons;
    private ChunkMap map;

    @BeforeAll
    public static void startJavaFx() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(started::countDown);
        }

        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @BeforeEach
    public void createMap() throws IOException {
        Path jar = tempDirectory.resolve("empty.jar");
        new ZipOutputStream(Files.newOutputStream(jar)).close();
        icons = new FixedColors(jar);
        map = new ChunkMap(icons);
    }

    @AfterEach
    public void closeIcons() {
        icons.close();
    }

    @Test
    public void usesTheSectionOfTheHighestBlock() {
        int[] heights = flat(16);
        heights[3] = 17;
        Image image = map.draw(at(0, 0), chunk(heights, null, "minecraft:stone", "minecraft:dirt"));
        assertEquals(16, image.getWidth());
        assertEquals(16, image.getHeight());
        assertBrightness(0.4, image, 0, 0);
        assertBrightness(0.6, image, 3, 0);
    }

    @Test
    public void drawsUnknownBlocksInGray() {
        Image image = map.draw(at(0, 0), chunk(flat(1), null, "somemod:machine"));
        assertEquals(Color.GRAY, image.getPixelReader().getColor(0, 0));
    }

    @Test
    public void colorsBlocksByTheirBiome() {
        NbtTag plains = chunk(flat(1), null, "minecraft:grass_block");
        assertBrightness(0.3, map.draw(at(0, 0), plains), 0, 0);

        CompoundTag entries = (CompoundTag) plains.children().get("");
        CompoundTag section = (CompoundTag) ((ListTag) entries.entries().get("sections")).get(0);
        Map<String, NbtTag> withBiome = new HashMap<>(section.entries());
        withBiome.put("biomes", new CompoundTag(Map.of("palette",
            new ListTag((byte) 8, List.of(new StringTag("minecraft:savanna"))))));
        Map<String, NbtTag> savanna = new HashMap<>(entries.entries());
        savanna.put("sections", new ListTag((byte) 10, List.of(new CompoundTag(withBiome))));
        assertBrightness(0.7, map.draw(at(1, 0), root(savanna)), 0, 0);
    }

    @Test
    public void leavesEmptyColumnsTransparent() {
        int[] heights = flat(1);
        heights[0] = 0;
        Image image = map.draw(at(0, 0), chunk(heights, null, "minecraft:stone"));
        assertEquals(0, image.getPixelReader().getColor(0, 0).getOpacity());
        assertBrightness(0.4, image, 0, 1);
    }

    @Test
    public void lightsSlopesFromTheNorth() {
        int[] heights = flat(5);
        heights[2 + 4 * 16] = 8;
        Image image = map.draw(at(0, 0), chunk(heights, null, "minecraft:stone"));
        assertBrightness(0.4, image, 2, 3);
        assertBrightness(0.48, image, 2, 4);
        assertBrightness(0.32, image, 2, 5);
        assertBrightness(0.4, image, 2, 6);
    }

    @Test
    public void shadesAcrossChunkBorders() {
        map.draw(at(4, 1), chunk(flat(5), null, "minecraft:stone"));
        Image south = map.draw(at(4, 2), chunk(flat(6), null, "minecraft:stone"));
        assertBrightness(0.48, south, 0, 0);
        assertBrightness(0.4, south, 0, 1);

        Image withoutNorth = map.draw(at(5, 2), chunk(flat(6), null, "minecraft:stone"));
        assertBrightness(0.4, withoutNorth, 0, 0);
    }

    @Test
    public void darkensWaterByItsDepth() {
        int[] floors = flat(15);
        floors[1] = 6;
        floors[2] = 1;
        Image image = map.draw(at(0, 0), chunk(flat(16), floors, "minecraft:water"));
        assertBrightness(0.5 * 1.17, image, 0, 0);
        assertBrightness(0.5 * 0.9, image, 1, 0);
        assertBrightness(0.5 * 0.75, image, 2, 0);

        Image deep = map.draw(at(1, 0), chunk(flat(48), flat(1), "minecraft:stone", "minecraft:stone",
            "minecraft:water"));
        assertBrightness(0.25, deep, 0, 0);
    }

    @Test
    public void drawsNothingWithoutFinishedTerrain() {
        assertNull(map.draw(at(0, 0), root(Map.of())));

        Map<String, NbtTag> unfinished = new HashMap<>(
            ((CompoundTag) chunk(flat(1), null, "minecraft:stone").children().get("")).entries());
        unfinished.put("Heightmaps", new CompoundTag(Map.of()));
        assertNull(map.draw(at(0, 0), root(unfinished)));
    }

    private static void assertBrightness(double expected, Image image, int x, int z) {
        assertEquals(expected, image.getPixelReader().getColor(x, z).getBrightness(), 0.01);
    }

    private static RegionChunk at(int x, int z) {
        return new RegionChunk(x, z, 0, 3, new byte[0]);
    }

    private static int[] flat(int height) {
        int[] heights = new int[256];
        Arrays.fill(heights, height);
        return heights;
    }

    private static NbtTag chunk(int[] heights, int[] floors, String... sectionBlocks) {
        NbtTag[] sections = new NbtTag[sectionBlocks.length];
        for (int index = 0; index < sections.length; index++) {
            var palette = new ListTag((byte) 10,
                List.of(new CompoundTag(Map.of("Name", new StringTag(sectionBlocks[index])))));
            sections[index] = new CompoundTag(Map.of(
                "Y", new ByteTag((byte) (index - 4)),
                "block_states", new CompoundTag(Map.of("palette", palette))));
        }

        Map<String, NbtTag> heightmaps = new HashMap<>();
        heightmaps.put("WORLD_SURFACE", pack(heights));
        if (floors != null) {
            heightmaps.put("OCEAN_FLOOR", pack(floors));
        }

        return root(Map.of(
            "yPos", new IntTag(-4),
            "sections", new ListTag((byte) 10, List.of(sections)),
            "Heightmaps", new CompoundTag(heightmaps)));
    }

    private static NbtTag root(Map<String, NbtTag> entries) {
        return new CompoundTag(Map.of("", new CompoundTag(entries)));
    }

    private static LongArrayTag pack(int[] heights) {
        long[] longs = new long[37];
        for (int index = 0; index < heights.length; index++) {
            longs[index / 7] |= (long) heights[index] << index % 7 * 9;
        }

        return new LongArrayTag(longs);
    }

    private static class FixedColors extends BlockIcons {
        private FixedColors(Path jar) throws IOException {
            super(jar, List.of());
        }

        @Override
        public synchronized Color findColor(String block, String biome) {
            return block.equals("minecraft:grass_block") ? BIOMES.get(biome) : COLORS.get(block);
        }
    }
}
