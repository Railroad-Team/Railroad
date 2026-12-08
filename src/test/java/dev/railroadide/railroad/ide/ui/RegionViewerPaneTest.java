package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.language.impl.RegionLanguageSupport;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageMatchInput;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.localization.Languages;
import dev.railroadide.railroad.minecraft.nbt.NbtSerializer;
import dev.railroadide.railroad.minecraft.nbt.io.NbtCompression;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.ByteTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.IntTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.ListTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.LongArrayTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;
import dev.railroadide.railroad.project.RailroadProject;
import dev.railroadide.railroad.ui.RRButton;
import dev.railroadide.railroad.ui.RRTextField;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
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
import dev.railroadide.railroad.ide.sst.provider.api.LanguageMatcher;

import static org.junit.jupiter.api.Assertions.*;

public class RegionViewerPaneTest {
    private static final int SECTOR_SIZE = 4096;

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
    public void matchesRegionFilesByExtension() {
        LanguageMatcher matcher = RegionLanguageSupport.INSTANCE.matcher();
        assertTrue(matcher.match(new LanguageMatchInput(Path.of("r.0.0.mca"), new byte[0])) > 0);
        assertEquals(0, matcher.match(new LanguageMatchInput(Path.of("level.dat"), new byte[0])));
    }

    @Test
    public void marksStoredChunksInTheGrid() throws Exception {
        RegionViewerPane pane = open(region(chunk(3, 7, 2, nbt(1)), chunk(31, 0, 2, nbt(2))));
        onFxThread(() -> {
            assertEquals(32 * 32, pane.lookupAll(".region-chunk").size());
            assertEquals(2, pane.lookupAll(".region-chunk-stored").size());
            assertNotNull(square(pane, 3, 7));
            assertNotNull(square(pane, 31, 0));
            return null;
        });
    }

    @Test
    public void showsAnEmptyFileAsAnEmptyGrid() throws Exception {
        RegionViewerPane pane = open(new byte[0]);
        onFxThread(() -> {
            assertEquals(32 * 32, pane.lookupAll(".region-chunk").size());
            assertEquals(0, pane.lookupAll(".region-chunk-stored").size());
            return null;
        });
    }

    @Test
    public void showsTheClickedChunkAndSelectsOnlyItsSquare() throws Exception {
        RegionViewerPane pane = open(region(chunk(0, 0, 2, nbt(1)), chunk(1, 0, 2, nbt(2))));
        click(pane, 0, 0);
        await(() -> Integer.valueOf(1).equals(shownValue(pane)));
        click(pane, 1, 0);
        await(() -> Integer.valueOf(2).equals(shownValue(pane)));
        onFxThread(() -> {
            assertFalse(isSelected(square(pane, 0, 0)));
            assertTrue(isSelected(square(pane, 1, 0)));
            return null;
        });
    }

    @Test
    public void ignoresAChunkThatIsParsedAfterAnotherWasSelected() throws Exception {
        byte[] slow = encode(Map.of("value", new IntTag(1), "longs", new LongArrayTag(new long[2_000_000])));
        RegionViewerPane pane = open(region(chunk(0, 0, 2, slow), chunk(1, 0, 2, nbt(2))));
        onFxThread(() -> {
            fireClick(square(pane, 0, 0));
            fireClick(square(pane, 1, 0));
            return null;
        });

        await(() -> Integer.valueOf(2).equals(shownValue(pane)));
        Thread.sleep(500);
        assertEquals(2, onFxThread(() -> shownValue(pane)));
    }

    @Test
    public void explainsChunksThatCannotBeRead() throws Exception {
        RegionViewerPane pane = open(region(chunk(0, 0, 130, new byte[0]), chunk(1, 0, 4, new byte[]{1}),
            chunk(2, 0, 127, new byte[]{1}), chunk(3, 0, 2, new byte[]{1, 2, 3}), chunk(4, 0, 2, nbt(5))));

        click(pane, 0, 0);
        awaitMessage(pane, L18n.localize("railroad.region.viewer.chunk_external"));
        click(pane, 1, 0);
        awaitMessage(pane, L18n.localize("railroad.region.viewer.chunk_compression", "4 (LZ4)"));
        click(pane, 2, 0);
        awaitMessage(pane, L18n.localize("railroad.region.viewer.chunk_compression", 127));
        click(pane, 3, 0);
        awaitMessage(pane, L18n.localize("railroad.region.viewer.chunk_invalid"));
        click(pane, 4, 0);
        await(() -> Integer.valueOf(5).equals(shownValue(pane)));
    }

    @Test
    public void showsAMessageForAFileThatCannotBeRead() throws Exception {
        RegionViewerPane truncated = open(new byte[100]);
        assertNotNull(onFxThread(() -> message(truncated)));

        RegionViewerPane missing = open(tempDirectory.resolve("missing.mca"));
        assertNotNull(onFxThread(() -> message(missing)));
    }

    @Test
    public void explainsTheSelectedChunk() throws Exception {
        byte[] data = encode(Map.of("sections", new CompoundTag(Map.of("0",
            new CompoundTag(Map.of("Y", new ByteTag((byte) -4)))))));
        RegionViewerPane pane = open(region(chunk(0, 0, 2, data)));
        click(pane, 0, 0);
        await(() -> {
            layout(pane);
            return pane.lookup(".nbt-viewer") instanceof NbtViewerPane viewer && viewer.treeView().getRoot() != null;
        });

        onFxThread(() -> {
            NbtViewerPane viewer = assertInstanceOf(NbtViewerPane.class, pane.lookup(".nbt-viewer"));
            viewer.treeView().getRoot().getChildren().getFirst().setExpanded(true);
            layout(pane);
            assertEquals("blocks -64 to -49",
                assertInstanceOf(Label.class, pane.lookup(".nbt-annotation")).getText());
            return null;
        });
    }

    @Test
    public void offersADownloadOnlyWhenTheVersionIsKnownAndItsJarIsMissing() throws Exception {
        assertFalse(offersDownload(open(region(chunk(0, 0, 2, nbt(1))))));

        writeLevel("railroad-test-version");
        assertTrue(offersDownload(open(region(chunk(0, 0, 2, nbt(1))))));
    }

    @Test
    public void showsTheRegionWhenItsVersionCannotBeRead() throws Exception {
        writeLevel("not\u0000a path");
        assertEquals(1, open(region(chunk(0, 0, 2, nbt(1)))).lookupAll(".region-chunk-stored").size());

        Files.write(tempDirectory.resolve("level.dat"), new byte[]{1, 2, 3});

        assertEquals(1, open(region(chunk(0, 0, 2, nbt(1)))).lookupAll(".region-chunk-stored").size());
    }

    @Test
    public void closesItsIconsEvenWhenTheyLoadAfterClosing() throws Exception {
        RegionViewerPane pane = open(new byte[0]);
        BlockIcons shown = emptyIcons("shown.jar");
        BlockIcons late = emptyIcons("late.jar");
        onFxThread(() -> {
            setIcons(pane, shown);
            assertNull(shown.findTexture("stone", List.of("all")));
            pane.close();
            setIcons(pane, late);
            return null;
        });

        assertThrows(IllegalStateException.class, () -> shown.findTexture("stone", List.of("all")));
        assertThrows(IllegalStateException.class, () -> late.findTexture("stone", List.of("all")));
    }

    @Test
    public void drawsFinishedChunksAndStillOpensThem() throws Exception {
        var palette = new ListTag((byte) 10, List.of(new CompoundTag(Map.of("Name", new StringTag("stone")))));
        var section = new CompoundTag(Map.of("Y", new ByteTag((byte) 0),
            "block_states", new CompoundTag(Map.of("palette", palette))));
        long[] heights = new long[37];
        Arrays.fill(heights, 0x0040201008040201L);
        byte[] finished = encode(Map.of("value", new IntTag(7), "yPos", new IntTag(0),
            "sections", new ListTag((byte) 10, List.of(section)),
            "Heightmaps", new CompoundTag(Map.of("WORLD_SURFACE", new LongArrayTag(heights)))));
        RegionViewerPane pane = open(region(chunk(0, 0, 2, new byte[]{1, 2, 3}), chunk(1, 0, 4, new byte[]{1}),
            chunk(2, 0, 2, nbt(1)), chunk(3, 0, 2, finished)));
        BlockIcons icons = emptyIcons("client.jar");
        onFxThread(() -> {
            setIcons(pane, icons);
            return null;
        });

        try {
            await(() -> isDrawn(square(pane, 3, 0)));
            onFxThread(() -> {
                for (int x = 0; x < 3; x++) {
                    assertFalse(isDrawn(square(pane, x, 0)));
                }

                return null;
            });

            click(pane, 3, 0);
            await(() -> Integer.valueOf(7).equals(shownValue(pane)));
        } finally {
            onFxThread(() -> {
                pane.close();
                return null;
            });
        }
    }

    @Test
    public void darkensChunksWithoutTheSearchedBlock() throws Exception {
        RegionViewerPane pane = open(region(
            chunk(0, 0, 2, blocks("minecraft:stone", "minecraft:spawner")),
            chunk(1, 0, 2, blocks("minecraft:stone", "minecraft:trial_spawner")),
            chunk(2, 0, 2, blocks("minecraft:stone", "examplemod:ore"))));

        search(pane, "stone");
        await(() -> brightChunks(pane).equals(List.of(0, 1, 2)));
        assertEquals(List.of(0, 1), search(pane, " Spawner "));
        assertEquals(List.of(1), search(pane, "trial"));
        assertEquals(List.of(2), search(pane, "examplemod:"));
        assertEquals(List.of(), search(pane, "diamond"));
        assertEquals(List.of(0, 1, 2), search(pane, ""));
    }

    @Test
    public void searchesTheOtherChunksWhenSomeCannotBeRead() throws Exception {
        RegionViewerPane pane = open(region(chunk(0, 0, 2, new byte[]{1, 2, 3}), chunk(1, 0, 4, new byte[]{1}),
            chunk(2, 0, 2, nbt(1)), chunk(3, 0, 2, blocks("minecraft:stone"))));

        search(pane, "stone");
        await(() -> brightChunks(pane).equals(List.of(3)));
        assertEquals(List.of(0, 1, 2, 3), search(pane, ""));
    }

    private static List<Integer> search(RegionViewerPane pane, String text) throws Exception {
        return onFxThread(() -> {
            assertInstanceOf(RRTextField.class, pane.lookup(".rr-text-field")).setText(text);
            return brightChunks(pane);
        });
    }

    private static List<Integer> brightChunks(RegionViewerPane pane) {
        return pane.lookupAll(".region-chunk-stored").stream()
            .filter(square -> !square.getPseudoClassStates().contains(PseudoClass.getPseudoClass("dimmed")))
            .map(GridPane::getColumnIndex).sorted().toList();
    }

    private static byte[] blocks(String... names) throws IOException {
        List<NbtTag> sections = Arrays.stream(names).<NbtTag>map(name -> new CompoundTag(Map.of("block_states",
            new CompoundTag(Map.of("palette", new ListTag((byte) 10,
                List.of(new CompoundTag(Map.of("Name", new StringTag(name))))))))))
            .toList();
        return encode(Map.of("sections", new ListTag((byte) 10, sections)));
    }

    private static boolean isDrawn(Node square) {
        List<Node> siblings = square.getParent().getChildrenUnmodifiable();
        return square.getStyleClass().contains("region-chunk-drawn") && siblings.stream().anyMatch(
            node -> node instanceof ImageView && GridPane.getColumnIndex(node).equals(GridPane.getColumnIndex(square))
                && GridPane.getRowIndex(node).equals(GridPane.getRowIndex(square))
                && siblings.indexOf(node) < siblings.indexOf(square));
    }

    private BlockIcons emptyIcons(String name) throws IOException {
        Path jar = tempDirectory.resolve(name);
        new ZipOutputStream(Files.newOutputStream(jar)).close();
        return new BlockIcons(jar, List.of());
    }

    private static void setIcons(RegionViewerPane pane, BlockIcons icons) throws ReflectiveOperationException {
        Method method = RegionViewerPane.class.getDeclaredMethod("setIcons", BlockIcons.class);
        method.setAccessible(true);
        method.invoke(pane, icons);
    }

    private void writeLevel(String version) throws IOException {
        Files.write(tempDirectory.resolve("level.dat"), encode(Map.of("Data", new CompoundTag(
            Map.of("Version", new CompoundTag(Map.of("Name", new StringTag(version))))))));
    }

    private static boolean offersDownload(RegionViewerPane pane) throws Exception {
        return onFxThread(() -> pane.lookupAll(".button").stream().anyMatch(RRButton.class::isInstance));
    }

    private RegionViewerPane open(byte[] content) throws Exception {
        return open(Files.write(tempDirectory.resolve("r.0.0.mca"), content));
    }

    private static RegionViewerPane open(Path file) throws Exception {
        RegionViewerPane pane = onFxThread(() -> {
            var created = new RegionViewerPane(new RailroadProject(file.getParent(), "Region", new WritableImage(1, 1)),
                file);
            new Scene(created, 1200, 800);
            return created;
        });

        await(() -> pane.getCenter() != null);
        onFxThread(() -> {
            layout(pane);
            return null;
        });

        return pane;
    }

    private static void layout(RegionViewerPane pane) {
        pane.applyCss();
        pane.layout();
    }

    private static Node square(RegionViewerPane pane, int x, int z) {
        return pane.lookupAll(".region-chunk-stored").stream()
            .filter(node -> GridPane.getColumnIndex(node) == x && GridPane.getRowIndex(node) == z).findFirst()
            .orElseThrow(() -> new AssertionError("No chunk at " + x + ", " + z));
    }

    private static boolean isSelected(Node square) {
        return square.getPseudoClassStates().contains(PseudoClass.getPseudoClass("selected"));
    }

    private static void click(RegionViewerPane pane, int x, int z) throws Exception {
        onFxThread(() -> {
            fireClick(square(pane, x, z));
            return null;
        });
    }

    private static void fireClick(Node square) {
        square.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
            false, false, false, false, true, false, false, true, false, false, null));
    }

    private static Integer shownValue(RegionViewerPane pane) {
        layout(pane);
        if (!(pane.lookup(".nbt-viewer") instanceof NbtViewerPane viewer) || viewer.treeView().getRoot() == null)
            return null;

        NbtTag value = viewer.treeView().getRoot().getValue().tag().children().get("value");
        return assertInstanceOf(IntTag.class, value).value();
    }

    private static String message(RegionViewerPane pane) {
        layout(pane);
        return pane.lookup(".region-viewer-message") instanceof Label label ? label.getText() : null;
    }

    private static void awaitMessage(RegionViewerPane pane, String expected) throws Exception {
        await(() -> expected.equals(message(pane)));
    }

    private static byte[] nbt(int value) throws IOException {
        return encode(Map.of("value", new IntTag(value)));
    }

    private static byte[] encode(Map<String, NbtTag> entries) throws IOException {
        return NbtCompression.ZLIB.compress(NbtSerializer.serialize(
            new CompoundTag(Map.of("", new CompoundTag(entries)))));
    }

    private static StoredChunk chunk(int x, int z, int compression, byte[] data) {
        return new StoredChunk(x, z, compression, data);
    }

    private static byte[] region(StoredChunk... chunks) {
        int sectors = 2 + List.of(chunks).stream().mapToInt(StoredChunk::sectors).sum();
        ByteBuffer file = ByteBuffer.allocate(sectors * SECTOR_SIZE);
        int sector = 2;
        for (StoredChunk chunk : chunks) {
            file.putInt((chunk.x() + chunk.z() * 32) * 4, sector << 8 | chunk.sectors());
            int position = sector * SECTOR_SIZE;
            file.putInt(position, chunk.data().length + 1);
            file.put(position + 4, (byte) chunk.compression());
            file.put(position + 5, chunk.data());
            sector += chunk.sectors();
        }

        return file.array();
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!onFxThread(condition)) {
            assertTrue(System.nanoTime() < deadline, "Timed out");
            Thread.sleep(5);
        }
    }

    private static <T> T onFxThread(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private record StoredChunk(int x, int z, int compression, byte[] data) {
        private int sectors() {
            return Math.ceilDiv(data.length + 5, SECTOR_SIZE);
        }
    }
}
