package dev.railroadide.railroad.ide.ui;

import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class BlockIconsTest {
    private static final String STONE_STATE = """
        {"variants": {"": {"model": "minecraft:block/stone"}}}""";

    private static final String PLAINS = "minecraft:plains";
    private static final List<String> KEYS = List.of("all", "side", "particle", "top");

    @TempDir
    public Path tempDirectory;
    private final Map<String, byte[]> files = new LinkedHashMap<>();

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

    @Test
    public void followsVariablesThroughTheParentModels() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"parent": "minecraft:block/cube_all", "textures": {"all": "minecraft:block/stone"}}""");
        model("cube_all", """
            {"parent": "block/cube", "textures": {"side": "#all", "particle": "#all"}}""");
        model("cube", "{}");
        assertTexture("minecraft:block/stone", "minecraft:stone");
        assertTexture("minecraft:block/stone", "stone");
    }

    @Test
    public void prefersTheTexturesOfTheChildModel() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"parent": "block/base", "textures": {"all": "block/child"}}""");
        model("base", """
            {"textures": {"all": "block/parent"}}""");
        assertTexture("block/child", "stone");
    }

    @Test
    public void choosesTheFirstKeyThatHasATexture() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"textures": {"top": "block/top", "bottom": "block/bottom", "side": "block/side"}}""");
        assertTexture("block/side", "stone");
    }

    @Test
    public void readsTexturesStoredAsObjects() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"textures": {"all": {"sprite": "block/glass", "force_translucent": true}}}""");
        assertTexture("block/glass", "stone");
    }

    @Test
    public void readsRandomVariantsAndMultipartBlockstates() throws IOException {
        blockstate("random", """
            {"variants": {"": [{"model": "block/first"}, {"model": "block/second"}]}}""");
        blockstate("fence", """
            {"multipart": [{"apply": {"model": "block/first"}}, {"apply": {"model": "block/second"}}]}""");
        model("first", """
            {"textures": {"all": "block/first"}}""");
        model("second", """
            {"textures": {"all": "block/second"}}""");
        assertTexture("block/first", "random");
        assertTexture("block/first", "fence");
    }

    @Test
    public void findsNothingForUnknownBlocksAndModelsWithoutTextures() throws IOException {
        blockstate("air", """
            {"variants": {"": {"model": "block/air"}}}""");
        blockstate("broken", """
            {"variants": {"": {"model": "block/missing"}}}""");
        model("air", "{}");
        assertTexture(null, "air");
        assertTexture(null, "broken");
        assertTexture(null, "somemod:machine");
    }

    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    public void stopsAtModelsAndVariablesThatReferToThemselves() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"parent": "block/other", "textures": {"all": "#side", "side": "#all", "particle": "block/stone"}}""");
        model("other", """
            {"parent": "minecraft:block/stone"}""");
        assertTexture("block/stone", "stone");
    }

    @Test
    public void loadsEachIconOnce() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"textures": {"all": "block/stone"}}""");
        texture("stone", 16, 32, new int[16 * 32]);
        try (BlockIcons icons = open()) {
            Image icon = icons.findIcon("minecraft:stone");
            assertNotNull(icon);
            assertFalse(icon.isError());
            assertEquals(16, icon.getWidth());
            assertEquals(32, icon.getHeight());
            assertSame(icon, icons.findIcon("minecraft:stone"));
        }
    }

    @Test
    public void hasNoIconWhenTheAssetsAreMissingOrDamaged() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"textures": {"all": "block/stone"}}""");
        blockstate("damaged", "[");
        blockstate("empty", "{}");
        try (BlockIcons icons = open()) {
            assertNull(icons.findIcon("stone"));
            assertNull(icons.findIcon("damaged"));
            assertNull(icons.findIcon("empty"));
            assertNull(icons.findIcon("unknown"));
        }
    }

    @Test
    public void showsTheSideAsTheIconAndTheTopOnMaps() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"textures": {"top": "block/top", "bottom": "block/bottom", "side": "block/side"}}""");
        texture("top", 1, 1, 0xFFFF0000);
        texture("bottom", 1, 1, 0xFF00FF00);
        texture("side", 1, 1, 0xFF0000FF);
        try (BlockIcons icons = open()) {
            assertEquals(Color.BLUE, icons.findIcon("stone").getPixelReader().getColor(0, 0));
            assertEquals(Color.RED, icons.findColor("stone", PLAINS));
        }
    }

    @Test
    public void averagesTheVisiblePixelsOfTheFirstFrame() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"textures": {"all": "block/stone"}}""");
        texture("stone", 2, 4, 0xFFFF0000, 0xFF0000FF, 0, 0, 0xFF00FF00, 0xFF00FF00, 0xFF00FF00, 0xFF00FF00);
        try (BlockIcons icons = open()) {
            assertColor(Color.color(0.5, 0, 0.5), icons.findColor("stone", PLAINS));
        }
    }

    @Test
    public void tintsTheGrayTexturesOfPlantsAndWaterByBiome() throws IOException {
        for (String block : List.of("grass_block", "oak_leaves", "leaf_litter", "water", "melon_stem", "redstone_wire",
            "stone")) {
            blockstate(block, STONE_STATE);
        }

        model("stone", """
            {"textures": {"all": "block/stone"}}""");
        texture("stone", 1, 1, 0xFFFFFFFF);
        biome("plains", "#010203", "#040506", "#070809");
        biome("swamp", "#111213", "#141516", "#171819");
        try (BlockIcons icons = open()) {
            assertColor(Color.web("#010203"), icons.findColor("minecraft:grass_block", PLAINS));
            assertColor(Color.web("#040506"), icons.findColor("minecraft:oak_leaves", PLAINS));
            assertColor(Color.web("#0a0b0c"), icons.findColor("minecraft:leaf_litter", PLAINS));
            assertColor(Color.web("#070809"), icons.findColor("minecraft:water", PLAINS));
            assertColor(Color.web("#e0c71c"), icons.findColor("minecraft:melon_stem", PLAINS));
            assertColor(Color.web("#4c0000"), icons.findColor("minecraft:redstone_wire", PLAINS));
            assertColor(Color.WHITE, icons.findColor("minecraft:stone", PLAINS));
            assertColor(Color.web("#111213"), icons.findColor("minecraft:grass_block", "minecraft:swamp"));
            assertColor(Color.web("#171819"), icons.findColor("minecraft:water", "minecraft:swamp"));
        }
    }

    @Test
    public void showsWhatIsInsideCauldronsAndFlowerPots() throws IOException {
        blockstate("water_cauldron", """
            {"variants": {"": {"model": "block/water_cauldron"}}}""");
        model("water_cauldron", """
            {"textures": {"top": "block/iron", "side": "block/iron", "content": "block/gray"}}""");
        blockstate("potted_fern", """
            {"variants": {"": {"model": "block/potted_fern"}}}""");
        model("potted_fern", """
            {"textures": {"particle": "block/iron", "plant": "block/gray"}}""");
        texture("iron", 1, 1, 0xFF000000);
        texture("gray", 1, 1, 0xFFFFFFFF);
        biome("plains", "#00ff00", "#ff0000", "#0000ff");
        try (BlockIcons icons = open()) {
            assertColor(Color.BLUE, icons.findColor("minecraft:water_cauldron", PLAINS));
            assertColor(Color.LIME, icons.findColor("minecraft:potted_fern", PLAINS));
        }
    }

    @Test
    public void leavesBlocksUntintedWhenTheBiomesCannotBeRead() throws IOException {
        blockstate("grass_block", STONE_STATE);
        model("stone", """
            {"textures": {"all": "block/stone"}}""");
        texture("stone", 1, 1, 0xFF808080);
        try (BlockIcons icons = open()) {
            assertColor(Color.web("#808080"), icons.findColor("minecraft:grass_block", PLAINS));
        }
    }

    @Test
    public void readsTheBlocksOfModsFromTheirFolders() throws IOException {
        model("cube_all", """
            {"textures": {"particle": "#all"}}""");
        Path assets = tempDirectory.resolve("mod/assets/testmod");
        Files.createDirectories(assets.resolve("blockstates"));
        Files.writeString(assets.resolve("blockstates/leaves.json"), """
            {"variants": {"": {"model": "testmod:block/leaves"}}}""");
        Files.createDirectories(assets.resolve("models/block"));
        Files.writeString(assets.resolve("models/block/leaves.json"), """
            {"parent": "minecraft:block/cube_all", "textures": {"all": "testmod:block/leaves"}}""");
        Files.createDirectories(assets.resolve("textures/block"));
        Files.write(assets.resolve("textures/block/leaves.png"), png(1, 1, 0xFFFF00FF));
        try (BlockIcons icons = open()) {
            assertEquals(Color.MAGENTA, icons.findIcon("testmod:leaves").getPixelReader().getColor(0, 0));
            assertColor(Color.MAGENTA, icons.findColor("testmod:leaves", PLAINS));
        }
    }

    @Test
    public void hasNoColorForUnknownOrInvisibleBlocks() throws IOException {
        blockstate("stone", STONE_STATE);
        model("stone", """
            {"textures": {"all": "block/stone"}}""");
        texture("stone", 1, 1, 0);
        try (BlockIcons icons = open()) {
            assertNull(icons.findColor("somemod:machine", PLAINS));
            assertEquals(Color.TRANSPARENT, icons.findColor("stone", PLAINS));
        }
    }

    @Test
    public void releasesTheJarWhenClosed() throws IOException {
        blockstate("stone", STONE_STATE);
        BlockIcons icons = open();
        icons.close();
        assertThrows(IllegalStateException.class, () -> icons.findTexture("stone", KEYS));
        assertNull(icons.findIcon("stone"));
    }

    private void assertTexture(String expected, String block) throws IOException {
        try (BlockIcons icons = open()) {
            assertEquals(expected, icons.findTexture(block, KEYS));
        }
    }

    private void blockstate(String name, String json) {
        files.put("assets/minecraft/blockstates/" + name + ".json", json.getBytes(StandardCharsets.UTF_8));
    }

    private void model(String name, String json) {
        files.put("assets/minecraft/models/block/" + name + ".json", json.getBytes(StandardCharsets.UTF_8));
    }

    private BlockIcons open() throws IOException {
        Path jar = tempDirectory.resolve("client.jar");
        try (var output = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> file : files.entrySet()) {
                output.putNextEntry(new ZipEntry(file.getKey()));
                output.write(file.getValue());
            }
        }

        return new BlockIcons(jar, List.of(tempDirectory.resolve("mod")));
    }

    private void biome(String name, String grass, String foliage, String water) {
        files.put("data/minecraft/worldgen/biome/" + name + ".json",
            """
                {"temperature": 1, "downfall": 1, "effects":
                {"grass_color": "%s", "foliage_color": "%s", "dry_foliage_color": "#0a0b0c", "water_color": "%s"}}"""
                .formatted(grass, foliage, water)
                .getBytes(StandardCharsets.UTF_8));
    }

    private void texture(String name, int width, int height, int... pixels) throws IOException {
        files.put("assets/minecraft/textures/block/" + name + ".png", png(width, height, pixels));
    }

    private static byte[] png(int width, int height, int... pixels) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, pixels, 0, width);
        var output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", output));
        return output.toByteArray();
    }

    private static void assertColor(Color expected, Color actual) {
        assertEquals(expected.getRed(), actual.getRed(), 0.01);
        assertEquals(expected.getGreen(), actual.getGreen(), 0.01);
        assertEquals(expected.getBlue(), actual.getBlue(), 0.01);
    }
}
