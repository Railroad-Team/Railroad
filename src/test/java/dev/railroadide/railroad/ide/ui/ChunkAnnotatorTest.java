package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.localization.Languages;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class ChunkAnnotatorTest {
    private static final List<String> PALETTE_ENTRY = List.of("sections", "0", "block_states", "palette", "1");
    private static final CompoundTag STONE = new CompoundTag(Map.of("Name", new StringTag("minecraft:stone")));

    @TempDir
    public Path tempDirectory;

    @BeforeAll
    public static void startJavaFx() throws Exception {
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(started::countDown);
        }

        assertTrue(started.await(10, TimeUnit.SECONDS));
        L18n.loadLanguage(Languages.EN_US);
    }

    @Test
    public void describesTheHeightOfASection() throws Exception {
        List<String> path = List.of("sections", "0");
        assertEquals("blocks -64 to -49", text(path, new CompoundTag(Map.of("Y", new ByteTag((byte) -4)))));
        assertEquals("blocks 0 to 15", text(path, new CompoundTag(Map.of("Y", new ByteTag((byte) 0)))));
        assertNull(annotate(null, path, new CompoundTag(Map.of())));
    }

    @Test
    public void describesABlockEntity() throws Exception {
        List<String> path = List.of("block_entities", "3");
        assertEquals("minecraft:chest at (10, -5, 200)", text(path, new CompoundTag(Map.of(
            "id", new StringTag("minecraft:chest"),
            "x", new IntTag(10), "y", new IntTag(-5), "z", new IntTag(200)))));
        assertNull(annotate(null, path, new CompoundTag(Map.of("id", new StringTag("minecraft:chest")))));
    }

    @Test
    public void namesPaletteEntriesWithoutIcons() throws Exception {
        assertEquals("minecraft:stone", text(PALETTE_ENTRY, STONE));
        assertNull(annotate(null, PALETTE_ENTRY, new CompoundTag(Map.of())));

        try (var icons = new BlockIcons(createEmptyJar(), List.of())) {
            assertInstanceOf(Label.class, annotate(icons, PALETTE_ENTRY, STONE));
        }
    }

    @Test
    public void showsTheFirstFrameOfAnAnimatedBlockIcon() throws Exception {
        try (var icons = new FixedIcons(createEmptyJar(), new WritableImage(16, 64))) {
            HBox note = assertInstanceOf(HBox.class, annotate(icons, PALETTE_ENTRY, STONE));
            ImageView icon = assertInstanceOf(ImageView.class, note.getChildren().getFirst());
            assertEquals(new Rectangle2D(0, 0, 16, 16), icon.getViewport());
            assertEquals(16, icon.getFitWidth());
            assertEquals("minecraft:stone", assertInstanceOf(Label.class, note.getChildren().getLast()).getText());
        }
    }

    @Test
    public void drawsAHeightmapWithXAcrossAndZDown() throws Exception {
        int[] heights = new int[256];
        Arrays.fill(heights, 100);
        heights[3] = 300;
        heights[5 * 16] = 200;
        Image image = heightmap(pack(heights));
        assertEquals(16, image.getWidth());
        assertEquals(16, image.getHeight());
        assertEquals(Color.WHITE, image.getPixelReader().getColor(3, 0));
        assertEquals(0.5, image.getPixelReader().getColor(0, 5).getBrightness(), 0.01);
        assertEquals(Color.BLACK, image.getPixelReader().getColor(0, 0));
        assertEquals(Color.BLACK, image.getPixelReader().getColor(15, 15));
    }

    @Test
    public void drawsAFlatHeightmapInOneShade() throws Exception {
        Image image = heightmap(new long[37]);
        assertEquals(0.5, image.getPixelReader().getColor(0, 0).getBrightness(), 0.01);
        assertEquals(image.getPixelReader().getColor(0, 0), image.getPixelReader().getColor(15, 15));
    }

    @Test
    public void ignoresOtherTags() throws Exception {
        assertNull(annotate(null, List.of("Heightmaps", "WORLD_SURFACE"), new LongArrayTag(new long[36])));
        assertNull(annotate(null, List.of("other", "WORLD_SURFACE"), new LongArrayTag(new long[37])));
        assertNull(annotate(null, List.of(), STONE));
        assertNull(annotate(null, List.of("sections"), STONE));
        assertNull(annotate(null, List.of("sections", "0", "biomes", "palette", "0"), new StringTag("plains")));
    }

    private Path createEmptyJar() throws IOException {
        Path jar = tempDirectory.resolve("empty.jar");
        new ZipOutputStream(Files.newOutputStream(jar)).close();
        return jar;
    }

    private static Image heightmap(long[] longs) throws Exception {
        Node note = annotate(null, List.of("Heightmaps", "WORLD_SURFACE"), new LongArrayTag(longs));
        return assertInstanceOf(ImageView.class, note).getImage();
    }

    private static long[] pack(int[] heights) {
        long[] longs = new long[37];
        for (int index = 0; index < heights.length; index++) {
            longs[index / 7] |= (long) heights[index] << index % 7 * 9;
        }

        return longs;
    }

    private static String text(List<String> path, NbtTag tag) throws Exception {
        return assertInstanceOf(Label.class, annotate(null, path, tag)).getText();
    }

    private static Node annotate(BlockIcons icons, List<String> path, NbtTag tag) throws Exception {
        var task = new FutureTask<>((Callable<Node>) () -> new ChunkAnnotator(icons).annotate(path, tag));
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private static class FixedIcons extends BlockIcons {
        private final Image icon;

        private FixedIcons(Path jar, Image icon) throws IOException {
            super(jar, List.of());
            this.icon = icon;
        }

        @Override
        public Image findIcon(String block) {
            return icon;
        }
    }
}
