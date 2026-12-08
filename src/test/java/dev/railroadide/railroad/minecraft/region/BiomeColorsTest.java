package dev.railroadide.railroad.minecraft.region;

import javafx.application.Platform;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class BiomeColorsTest {
    @TempDir
    public Path folder;
    private Path jar;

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
    public void createAssets() throws IOException {
        jar = folder.resolve("client.jar");
        new ZipOutputStream(Files.newOutputStream(jar)).close();

        // Each pixel stores its own position, so that the color shows which one was picked.
        var map = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 256; x++) {
            for (int y = 0; y < 256; y++) {
                map.setRGB(x, y, x << 16 | y << 8);
            }
        }

        Path maps = Files.createDirectories(folder.resolve("assets/minecraft/textures/colormap"));
        ImageIO.write(map, "png", maps.resolve("grass.png").toFile());
        ImageIO.write(map, "png", maps.resolve("foliage.png").toFile());
        biome("minecraft", "plains", """
            {"temperature": 0.8, "downfall": 0.4, "effects": {"water_color": 4159204}}""");
    }

    @Test
    public void picksColorsByTemperatureAndRainfall() throws IOException {
        BiomeColors plains = load("minecraft:plains");
        Color expected = Color.rgb(50, 173, 0);
        assertEquals(expected, plains.grass());
        assertEquals(expected, plains.foliage());
        assertEquals(Color.web("#3f76e4"), plains.water());
    }

    @Test
    public void usesTheFoliageColorForDryLeavesBeforeTheyHadTheirOwn() throws IOException {
        BiomeColors older = load("minecraft:plains");
        assertEquals(older.foliage(), older.dryFoliage());

        var map = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
        map.setRGB(50, 173, 0xFF0000);
        ImageIO.write(map, "png", folder.resolve("assets/minecraft/textures/colormap/dry_foliage.png").toFile());
        assertEquals(Color.RED, load("minecraft:plains").dryFoliage());
    }

    @Test
    public void limitsExtremeTemperatures() throws IOException {
        biome("minecraft", "desert", """
            {"temperature": 2.0, "downfall": 0.0, "effects": {"water_color": 0}}""");
        biome("minecraft", "ice", """
            {"temperature": -0.5, "downfall": 1.0, "effects": {"water_color": 255}}""");
        assertEquals(Color.rgb(0, 255, 0), load("minecraft:desert").grass());
        assertEquals(Color.BLACK, load("minecraft:desert").water());
        assertEquals(Color.rgb(255, 255, 0), load("minecraft:ice").grass());
        assertEquals(Color.BLUE, load("minecraft:ice").water());
    }

    @Test
    public void prefersTheColorsOfTheBiome() throws IOException {
        biome("minecraft", "badlands",
            """
                {"temperature": 2.0, "downfall": 0.0, "effects":
                {"grass_color": "#90814d", "foliage_color": 10387789, "dry_foliage_color": 8082228, "water_color": "#3f76e4"}}""");
        assertEquals(new BiomeColors(Color.web("#90814d"), Color.web("#9e814d"), Color.web("#7b5334"),
            Color.web("#3f76e4")),
            load("minecraft:badlands"));
    }

    @Test
    public void appliesTheGrassModifiers() throws IOException {
        biome("minecraft", "swamp", """
            {"temperature": 0.8, "downfall": 0.9, "effects":
            {"grass_color_modifier": "swamp", "water_color": 0}}""");
        biome("minecraft", "dark_forest", """
            {"temperature": 0.7, "downfall": 0.8, "effects":
            {"grass_color": "#79c05a", "grass_color_modifier": "dark_forest", "water_color": 0}}""");
        assertEquals(Color.web("#6a7039"), load("minecraft:swamp").grass());

        Color darkForest = load("minecraft:dark_forest").grass();
        assertEquals(0x50 / 255.0, darkForest.getRed(), 0.01);
        assertEquals(0x7a / 255.0, darkForest.getGreen(), 0.01);
        assertEquals(0x32 / 255.0, darkForest.getBlue(), 0.01);
    }

    @Test
    public void readsTheBiomesOfModsAndUsesPlainsForUnknownOnes() throws IOException {
        biome("testmod", "red", """
            {"temperature": 1, "downfall": 1, "effects":
            {"grass_color": "#ff0000", "foliage_color": "#ff0000", "water_color": "#ff0000"}}""");
        assertEquals(new BiomeColors(Color.RED, Color.RED, Color.RED, Color.RED), load("testmod:red"));
        assertEquals(load("minecraft:plains"), load("othermod:unknown"));
    }

    @Test
    public void failsWhenTheFilesAreMissing() throws IOException {
        Files.delete(folder.resolve("assets/minecraft/textures/colormap/foliage.png"));
        assertThrows(IOException.class, () -> load("minecraft:plains"));

        try (var assets = new GameAssets(jar, List.of())) {
            assertThrows(IOException.class, () -> BiomeColors.load(assets, "minecraft:plains"));
        }
    }

    private BiomeColors load(String biome) throws IOException {
        try (var assets = new GameAssets(jar, List.of(folder))) {
            return BiomeColors.load(assets, biome);
        }
    }

    private void biome(String namespace, String name, String json) throws IOException {
        Path biomes = Files.createDirectories(folder.resolve("data/" + namespace + "/worldgen/biome"));
        Files.writeString(biomes.resolve(name + ".json"), json);
    }
}
