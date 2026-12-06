package dev.railroadide.railroad.ide.ui.editor;

import dev.railroadide.railroad.ide.language.EditorOpenView;
import dev.railroadide.railroad.ide.sst.document.api.*;
import javafx.application.Platform;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class EditorFileBackingTest {
    private static final byte[] ORIGINAL = {0x0A, 0x00, 0x00, 0x00};

    private static final byte[] EDITED = {0x0A, 0x00, 0x01, 0x7F, 0x00};

    private static final byte[] EXTERNAL = {0x1F, (byte) 0x8B, 0x08};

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
    public void savesBinaryEditsAndCommitsTheOverlay() throws Exception {
        Path file = writeOriginal();
        MemoryHost host = onFxThread(() -> open(file));
        try {
            onFxThread(() -> {
                assertTrue(host.backing.isInitialContentLoaded());
                assertArrayEquals(ORIGINAL, host.content);
                assertEquals(EditorSaveState.CLEAN, host.backing.saveState());

                host.edit(EDITED);
                assertEquals(EditorSaveState.DIRTY, host.backing.saveState());
                DocumentState dirty = host.store.state(host.backing.getDocumentId()).orElseThrow();
                assertArrayEquals(EDITED, assertInstanceOf(BinaryDocumentSnapshot.class, dirty.overlay()).copyBytes());

                assertTrue(host.backing.saveNow());
                assertEquals(EditorSaveState.CLEAN, host.backing.saveState());
                DocumentState saved = host.store.state(host.backing.getDocumentId()).orElseThrow();
                assertNull(saved.overlay());
                assertArrayEquals(EDITED, assertInstanceOf(BinaryDocumentSnapshot.class, saved.backing()).copyBytes());
                return null;
            });

            assertArrayEquals(EDITED, Files.readAllBytes(file));
        } finally {
            close(host);
        }
    }

    @Test
    public void reloadsExternalChangesWhenThereAreNoUnsavedEdits() throws Exception {
        Path file = writeOriginal();
        MemoryHost host = onFxThread(() -> open(file));
        try {
            Files.write(file, EXTERNAL);
            onFxThread(() -> {
                handleExternalChange(host);
                return null;
            });

            onFxThread(() -> {
                assertArrayEquals(EXTERNAL, host.content);
                assertTrue(host.presented.isEmpty());
                assertFalse(host.backing.hasPendingExternalChange());
                assertEquals(EditorSaveState.CLEAN, host.backing.saveState());
                assertArrayEquals(EXTERNAL, assertInstanceOf(BinaryDocumentSnapshot.class,
                    host.store.current(host.backing.getDocumentId()).orElseThrow()).copyBytes());
                return null;
            });
        } finally {
            close(host);
        }
    }

    @Test
    public void presentsConflictingExternalChangesAndKeepsLocalEditsOnRequest() throws Exception {
        Path file = writeOriginal();
        MemoryHost host = onFxThread(() -> open(file));
        try {
            onFxThread(() -> {
                host.edit(EDITED);
                return null;
            });

            Files.write(file, EXTERNAL);
            onFxThread(() -> {
                handleExternalChange(host);
                return null;
            });

            onFxThread(() -> {
                assertEquals(1, host.presented.size());
                assertArrayEquals(EXTERNAL, host.presented.getFirst());
                assertTrue(host.backing.hasPendingExternalChange());
                assertArrayEquals(EDITED, host.content);
                assertFalse(host.backing.saveNow());

                host.backing.resolveExternalChange(false);
                assertFalse(host.backing.hasPendingExternalChange());
                assertEquals(EditorSaveState.CLEAN, host.backing.saveState());
                return null;
            });

            assertArrayEquals(EDITED, Files.readAllBytes(file));
        } finally {
            close(host);
        }
    }

    @Test
    public void reloadsPresentedExternalChangesOnRequest() throws Exception {
        Path file = writeOriginal();
        MemoryHost host = onFxThread(() -> open(file));
        try {
            onFxThread(() -> {
                host.edit(EDITED);
                return null;
            });

            Files.write(file, EXTERNAL);
            onFxThread(() -> {
                handleExternalChange(host);
                return null;
            });

            onFxThread(() -> {
                host.backing.resolveExternalChange(true);
                assertArrayEquals(EXTERNAL, host.content);
                assertFalse(host.backing.hasPendingExternalChange());
                assertEquals(EditorSaveState.CLEAN, host.backing.saveState());
                assertNull(host.store.state(host.backing.getDocumentId()).orElseThrow().overlay());
                return null;
            });

            assertArrayEquals(EXTERNAL, Files.readAllBytes(file));
        } finally {
            close(host);
        }
    }

    @Test
    public void closingSavesPendingEditsUnlessDiscarded() throws Exception {
        Path saved = writeOriginal();
        MemoryHost savedHost = onFxThread(() -> open(saved));
        onFxThread(() -> {
            savedHost.edit(EDITED);
            savedHost.backing.close();
            assertTrue(savedHost.backing.isEditorClosed());
            return null;
        });

        assertArrayEquals(EDITED, Files.readAllBytes(saved));

        Path discarded = Files.write(tempDirectory.resolve("discarded.dat"), ORIGINAL);
        MemoryHost discardedHost = onFxThread(() -> open(discarded));
        onFxThread(() -> {
            discardedHost.edit(EDITED);
            discardedHost.backing.discardChangesOnClose();
            discardedHost.backing.close();
            assertTrue(discardedHost.backing.isEditorClosed());
            assertNull(discardedHost.store.state(discardedHost.backing.getDocumentId()).orElseThrow().overlay());
            return null;
        });

        assertArrayEquals(ORIGINAL, Files.readAllBytes(discarded));
    }

    @Test
    public void restoresARetainedBinaryDraftAsDirty() throws Exception {
        Path file = writeOriginal();
        MemoryHost first = onFxThread(() -> open(file));
        onFxThread(() -> {
            first.edit(EDITED);
            first.backing.closeRetainingDraft();
            return null;
        });

        onFxThread(() -> {
            DocumentState retained = first.store.state(first.backing.getDocumentId()).orElseThrow();
            var reopened = new MemoryHost(first.store);
            reopened.backing = new EditorFileBacking<>(first.backing.getDocumentId(), file, "nbt", reopened);
            reopened.backing.load(new byte[0]);
            reopened.notifying = true;
            reopened.backing.restoreOverlay(retained.overlay(), retained.backing().version(), retained.isStale());
            reopened.backing.setDocumentStore(first.store);
            assertArrayEquals(EDITED, reopened.content);
            assertEquals(EditorSaveState.DIRTY, reopened.backing.saveState());
            assertThrows(IllegalArgumentException.class, () -> reopened.backing.restoreOverlay(
                new TextDocumentSnapshot(first.backing.getDocumentId(), DocumentUri.fromPath(file),
                    new DocumentVersion(99), "nbt", "text", StandardCharsets.UTF_8),
                null, false));
            reopened.backing.discardChangesOnClose();
            reopened.backing.close();
            return null;
        });

        assertArrayEquals(ORIGINAL, Files.readAllBytes(file));
    }

    @Test
    public void nonTextViewsExposeTheirFileEditor() throws Exception {
        Path file = writeOriginal();
        MemoryHost host = onFxThread(() -> open(file));
        try {
            EditorOpenView view = EditorOpenView.ofFileEditor(new StackPane(), host.backing, "nbt");
            assertSame(host.backing, view.fileEditor());
            assertNull(view.activeEditor());
            assertTrue(view.textEditor().isEmpty());
        } finally {
            close(host);
        }
    }

    private Path writeOriginal() throws Exception {
        return Files.write(tempDirectory.resolve("level.dat"), ORIGINAL);
    }

    private static MemoryHost open(Path file) {
        var store = new DefaultDocumentStore("binary-backing", new WorkspaceConfigurationSnapshot(0, Set.of()));
        var host = new MemoryHost(store);
        host.backing = new EditorFileBacking<>(DocumentId.create(), file, "nbt", host);
        host.backing.load(new byte[0]);
        host.notifying = true;
        store.publishBacking(host.backing.captureSnapshot());
        host.backing.setDocumentStore(store);
        return host;
    }

    private static void close(MemoryHost host) throws Exception {
        onFxThread(() -> {
            host.backing.discardChangesOnClose();
            host.backing.close();
            return null;
        });
    }

    private static void handleExternalChange(MemoryHost host) throws ReflectiveOperationException {
        Method method = EditorFileBacking.class.getDeclaredMethod("handleExternalChange", Path.class);
        method.setAccessible(true);
        method.invoke(host.backing, host.backing.getFilePath());
    }

    private static <T> T onFxThread(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }

    private static final class MemoryHost extends BinaryContentHost {
        private final DocumentStore store;
        private final List<byte[]> presented = new CopyOnWriteArrayList<>();
        private EditorFileBacking<byte[], BinaryDocumentSnapshot> backing;
        private volatile byte[] content = new byte[0];
        private boolean notifying;

        private MemoryHost(DocumentStore store) {
            this.store = store;
        }

        private void edit(byte[] edited) {
            content = edited;
            backing.contentChanged();
        }

        @Override
        public byte[] content() {
            return content;
        }

        @Override
        public void replaceContent(byte[] replacement) {
            content = replacement;
            if (notifying) {
                backing.contentChanged();
            }
        }

        @Override
        public void showExternalChange(byte[] disk) {
            presented.add(disk);
        }

        @Override
        public void closeExternalChange() {
        }
    }
}
