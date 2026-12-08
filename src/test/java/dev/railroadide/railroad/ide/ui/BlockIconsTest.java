package dev.railroadide.railroad.ide.ui;

import javafx.application.Platform;
import javafx.scene.image.Image;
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
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class BlockIconsTest {
    private static final String STONE_STATE = """
        {"variants": {"": {"model": "minecraft:block/stone"}}}""";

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
    public void choosesTheSideBeforeTheEnds() throws IOException {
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
        files.put("assets/minecraft/textures/block/stone.png", png(16, 32));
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
    public void releasesTheJarWhenClosed() throws IOException {
        blockstate("stone", STONE_STATE);
        BlockIcons icons = open();
        icons.close();
        assertThrows(IllegalStateException.class, () -> icons.findTexture("stone"));
        assertNull(icons.findIcon("stone"));
    }

    private void assertTexture(String expected, String block) throws IOException {
        try (BlockIcons icons = open()) {
            assertEquals(expected, icons.findTexture(block));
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

        return new BlockIcons(jar);
    }

    private static byte[] png(int width, int height) throws IOException {
        var output = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB), "png", output));
        return output.toByteArray();
    }
}
