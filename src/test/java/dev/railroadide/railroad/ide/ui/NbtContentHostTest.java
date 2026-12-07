package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.sst.document.api.BinaryDocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.DefaultDocumentStore;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceConfigurationSnapshot;
import dev.railroadide.railroad.ide.ui.editor.EditorFileBacking;
import dev.railroadide.railroad.ide.ui.editor.EditorSaveState;
import dev.railroadide.railroad.minecraft.nbt.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.NbtTag;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class NbtContentHostTest {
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
    }

    @Test
    public void reportsTheParsedRootOfAValidFile() throws Exception {
        Path file = Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.uncompressed.nbt"));
        var listener = new RecordingListener();
        NbtContentHost host = onFxThread(() -> open(file, listener));
        try {
            listener.awaitEvents("parsed");
            NbtTag.CompoundTag root = assertInstanceOf(NbtTag.CompoundTag.class, listener.root);
            NbtTag.CompoundTag level = assertInstanceOf(NbtTag.CompoundTag.class, root.entries().get("Level"));
            assertEquals(32, level.entries().size());
            assertArrayEquals(Files.readAllBytes(file), host.content());
            assertEquals(EditorSaveState.CLEAN, host.backing().saveState());
        } finally {
            close(host);
        }
    }

    @Test
    public void reportsInvalidContentWithoutFailingTheLoad() throws Exception {
        Path file = Files.write(tempDirectory.resolve("level.dat"), fixture("truncated.nbt"));
        var listener = new RecordingListener();
        NbtContentHost host = onFxThread(() -> open(file, listener));
        try {
            listener.awaitEvents("invalid");
            assertNotNull(listener.error);
            assertTrue(host.backing().isInitialContentLoaded());
            assertEquals(EditorSaveState.CLEAN, host.backing().saveState());
        } finally {
            close(host);
        }
    }

    @Test
    public void reportsAMissingFileAsEmpty() throws Exception {
        var listener = new RecordingListener();
        NbtContentHost host = onFxThread(() -> open(tempDirectory.resolve("missing.dat"), listener));
        try {
            assertEquals(List.of("empty"), listener.events);
            assertArrayEquals(new byte[0], host.content());
        } finally {
            close(host);
        }
    }

    @Test
    public void decompressesGzipFiles() throws Exception {
        assertParsesLikeTheUncompressedFixture(fixture("all_tags.nbt"));
        assertParsesLikeTheUncompressedFixture(gzip(fixture("all_tags.uncompressed.nbt")));
    }

    @Test
    public void decompressesZlibFiles() throws Exception {
        assertParsesLikeTheUncompressedFixture(fixture("all_tags.zlib.nbt"));
    }

    @Test
    public void decompressesZlibAtEveryCompressionLevel() throws Exception {
        byte[] uncompressed = fixture("all_tags.uncompressed.nbt");
        for (int level = Deflater.NO_COMPRESSION; level <= Deflater.BEST_COMPRESSION; level++) {
            assertParsesLikeTheUncompressedFixture(zlib(uncompressed, level));
        }
    }

    @Test
    public void reportsCorruptCompressedContentAsInvalid() throws Exception {
        byte[] gzip = gzip(fixture("all_tags.uncompressed.nbt"));
        for (int index = 10; index < gzip.length - 8; index++) {
            gzip[index] ^= (byte) 0x5A;
        }

        byte[] truncatedGzip = gzip(fixture("all_tags.uncompressed.nbt"));
        truncatedGzip = Arrays.copyOf(truncatedGzip, truncatedGzip.length / 2);

        byte[] zlib = zlib(fixture("all_tags.uncompressed.nbt"), Deflater.DEFAULT_COMPRESSION);
        for (int index = 2; index < zlib.length; index++) {
            zlib[index] ^= (byte) 0x5A;
        }

        for (byte[] data : List.of(gzip, truncatedGzip, zlib)) {
            assertReportedInvalid(data);
        }
    }

    @Test
    public void reportsInvalidNbtInsideValidCompressionAsInvalid() throws Exception {
        byte[] truncated = fixture("truncated.nbt");
        assertReportedInvalid(gzip(truncated));
        assertReportedInvalid(zlib(truncated, Deflater.DEFAULT_COMPRESSION));
    }

    @Test
    public void reportsReloadedExternalChangesAndPublishesThemAsTheBacking() throws Exception {
        Path file = Files.write(tempDirectory.resolve("level.dat"), fixture("truncated.nbt"));
        var listener = new RecordingListener();
        NbtContentHost host = onFxThread(() -> open(file, listener));
        try {
            listener.awaitEvents("invalid");
            byte[] valid = fixture("all_tags.uncompressed.nbt");
            Files.write(file, valid);
            onFxThread(() -> {
                handleExternalChange(host.backing());
                return null;
            });

            listener.awaitEvents("invalid", "closed", "parsed");
            onFxThread(() -> {
                assertArrayEquals(valid, host.content());
                assertEquals(EditorSaveState.CLEAN, host.backing().saveState());
                assertArrayEquals(valid, assertInstanceOf(BinaryDocumentSnapshot.class,
                    host.backing().documentStore().current(host.backing().getDocumentId()).orElseThrow())
                    .copyBytes());
                return null;
            });
        } finally {
            close(host);
        }
    }

    @Test
    public void reportsOnlyTheLatestContentOnTheFxThread() throws Exception {
        byte[] valid = fixture("all_tags.uncompressed.nbt");
        Path file = Files.write(tempDirectory.resolve("level.dat"), fixture("truncated.nbt"));
        var listener = new RecordingListener();
        NbtContentHost host = onFxThread(() -> {
            NbtContentHost opened = open(file, listener);
            assertEquals(List.of(), listener.events);
            opened.replaceContent(new byte[0]);
            for (int replacement = 0; replacement < 20; replacement++) {
                opened.replaceContent(valid.clone());
            }

            Thread.sleep(200);
            return opened;
        });

        try {
            listener.awaitEvents("empty", "parsed");
            Thread.sleep(200);
            listener.awaitEvents("empty", "parsed");
            assertTrue(listener.alwaysOnFxThread);
        } finally {
            close(host);
        }
    }

    private static NbtContentHost open(Path file, RecordingListener listener) {
        var store = new DefaultDocumentStore("nbt-host", new WorkspaceConfigurationSnapshot(0, Set.of()));
        var host = new NbtContentHost(DocumentId.create(), file, "nbt", listener);
        host.load();
        store.publishBacking(host.backing().captureSnapshot());
        host.backing().setDocumentStore(store);
        return host;
    }

    private static void close(NbtContentHost host) throws Exception {
        onFxThread(() -> {
            host.backing().discardChangesOnClose();
            host.backing().close();
            return null;
        });
    }

    private static byte[] fixture(String name) throws Exception {
        try (InputStream input = NbtContentHostTest.class.getResourceAsStream("/nbt/" + name)) {
            assertNotNull(input, name);
            return input.readAllBytes();
        }
    }

    private void assertParsesLikeTheUncompressedFixture(byte[] data) throws Exception {
        Path file = Files.write(tempDirectory.resolve("level.dat"), data);
        var listener = new RecordingListener();
        NbtContentHost host = onFxThread(() -> open(file, listener));
        try {
            listener.awaitEvents("parsed");
            assertEquals(NbtParser.parse(fixture("all_tags.uncompressed.nbt")).toString(), listener.root.toString());
            assertArrayEquals(data, host.content());
        } finally {
            close(host);
        }
    }

    private void assertReportedInvalid(byte[] data) throws Exception {
        Path file = Files.write(tempDirectory.resolve("level.dat"), data);
        var listener = new RecordingListener();
        NbtContentHost host = onFxThread(() -> open(file, listener));
        try {
            listener.awaitEvents("invalid");
            assertNotNull(listener.error.getMessage());
        } finally {
            close(host);
        }
    }

    private static byte[] gzip(byte[] data) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (OutputStream out = new GZIPOutputStream(bytes)) {
            out.write(data);
        }

        return bytes.toByteArray();
    }

    private static byte[] zlib(byte[] data, int level) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var deflater = new Deflater(level);
        try (OutputStream out = new DeflaterOutputStream(bytes, deflater)) {
            out.write(data);
        } finally {
            deflater.end();
        }

        return bytes.toByteArray();
    }

    private static void handleExternalChange(EditorFileBacking<?, ?> backing) throws ReflectiveOperationException {
        Method method = EditorFileBacking.class.getDeclaredMethod("handleExternalChange", Path.class);
        method.setAccessible(true);
        method.invoke(backing, backing.getFilePath());
    }

    private static <T> T onFxThread(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private static final class RecordingListener implements NbtContentHost.Listener {
        private final List<String> events = new CopyOnWriteArrayList<>();
        private volatile NbtTag root;
        private volatile NbtParseException error;
        private volatile boolean alwaysOnFxThread = true;

        private void awaitEvents(String... expected) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (events.size() < expected.length && System.nanoTime() < deadline) {
                Thread.sleep(5);
            }

            assertEquals(List.of(expected), events, () -> String.valueOf(error));
        }

        private void record(String event) {
            alwaysOnFxThread &= Platform.isFxApplicationThread();
            events.add(event);
        }

        @Override
        public void contentParsed(NbtTag root) {
            this.root = root;
            record("parsed");
        }

        @Override
        public void contentInvalid(NbtParseException error) {
            this.error = error;
            record("invalid");
        }

        @Override
        public void contentEmpty() {
            record("empty");
        }

        @Override
        public void externalChangeShown(byte[] disk) {
            events.add("shown");
        }

        @Override
        public void externalChangeClosed() {
            events.add("closed");
        }
    }
}
