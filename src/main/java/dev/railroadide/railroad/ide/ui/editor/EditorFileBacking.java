package dev.railroadide.railroad.ide.ui.editor;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.sst.document.api.*;
import dev.railroadide.railroad.plugin.defaults.FileSystemDocument;
import dev.railroadide.railroad.plugin.spi.dto.Document;
import dev.railroadide.railroad.plugin.spi.events.DocumentEvent;
import dev.railroadide.railroad.utility.ShutdownHooks;
import dev.railroadide.railroad.utility.javafx.JavaFXUtils;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Keeps an editor's in-memory content synchronized with its backing file and the project document store,
 * independently of how the content is presented or edited.
 * <p>
 * The backing owns save state, autosaving, store publication of overlays and backings, the file watcher,
 * detection and resolution of external changes, draft restoration, relocation and deletion. Its {@link Host}
 * supplies the content-specific parts: reading, writing and comparing content, building snapshots and presenting
 * external changes.
 * <p>
 * The owning editor calls {@link #load()} during construction, wires its change notifications to
 * {@link #contentChanged()}, then calls {@link #startWatching()}. Call mutating operations on the JavaFX thread
 * unless stated otherwise. {@link #lock()} guards all persistence state and may be held by the host for operations
 * that must not interleave with saving.
 *
 * @param <C> in-memory and on-disk content representation, such as {@code String} or {@code byte[]}
 * @param <S> snapshot type carrying that content
 */
public final class EditorFileBacking<C, S extends DocumentSnapshot> implements FileBackedEditor {
    private static final Duration SAVE_DELAY = Duration.ofMillis(400);

    private static final ScheduledExecutorService SAVE_EXECUTOR = Executors.newScheduledThreadPool(
        Math.max(2, Runtime.getRuntime().availableProcessors() / 2),
        namedThreadFactory("railroad-editor-save-"));

    static {
        ShutdownHooks.addHook(() -> {
            SAVE_EXECUTOR.shutdown();
            try {
                if (!SAVE_EXECUTOR.awaitTermination(5, TimeUnit.SECONDS)) {
                    SAVE_EXECUTOR.shutdownNow();
                }
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
                SAVE_EXECUTOR.shutdownNow();
            }
        });
    }

    private final DocumentId documentId;
    private final String languageId;
    private final Host<C, S> host;
    private final Object lock = new Object();
    private final ExecutorService watcherExecutor = Executors.newSingleThreadExecutor(
        namedThreadFactory("railroad-editor-watch-"));
    private final ReadOnlyObjectWrapper<EditorSaveState> saveState = new ReadOnlyObjectWrapper<>(this, "saveState",
        EditorSaveState.CLEAN);
    private final AtomicReference<C> lastSavedContent = new AtomicReference<>();
    private final AtomicReference<S> pendingSnapshot = new AtomicReference<>();
    private final AtomicLong editVersion = new AtomicLong();
    private final AtomicLong savedVersion = new AtomicLong();

    private volatile Path filePath;
    private volatile DocumentStore documentStore;
    private volatile boolean initialContentLoaded;
    private volatile boolean backingReadFailed;
    private volatile boolean backingFileMissing;
    private volatile boolean discardChangesOnClose;
    private volatile boolean closed;
    private boolean retainDraftOnClose;
    private boolean applyingExternalContent;
    private volatile boolean contentChanging;
    private WatchService watchService;
    private ScheduledFuture<?> pendingSaveTask;
    private C pendingExternalContent;
    private C displayedExternalContent;

    /**
     * Supplies the content-specific operations of an {@link EditorFileBacking}.
     *
     * @param <C> content representation
     * @param <S> snapshot type carrying that content
     */
    public interface Host<C, S extends DocumentSnapshot> {
        /**
         * Reads the complete content of a backing file. Called from any thread.
         *
         * @param path file to read
         * @return the file content as stored on disk
         * @throws IOException if the file cannot be read or decoded
         */
        C read(Path path) throws IOException;

        /**
         * Writes content to a backing file, creating or truncating it. Called from any thread while holding the lock.
         *
         * @param path destination file whose parent directory exists
         * @param content in-memory content to persist
         * @return the exact content written, which becomes the saved disk baseline
         * @throws IOException if writing fails
         */
        C write(Path path, C content) throws IOException;

        /**
         * Returns the current in-memory content.
         *
         * @return current content
         */
        C content();

        /**
         * Replaces the in-memory content with disk or restored content. Any resulting change notification is treated
         * as a reload rather than a user edit.
         *
         * @param content replacement content
         */
        void replaceContent(C content);

        /**
         * Called before an explicit save, so the host can apply input that is still being entered.
         */
        default void beforeSave() {
        }

        /**
         * Compares two contents exactly.
         *
         * @param first first content
         * @param second second content
         * @return whether both are identical
         */
        boolean same(C first, C second);

        /**
         * Compares in-memory and disk content, ignoring differences the host normalizes away on load, such as line
         * separators. Defaults to {@link #same(Object, Object)}.
         *
         * @param first first content
         * @param second second content
         * @return whether both represent the same document content
         */
        default boolean equivalent(C first, C second) {
            return same(first, second);
        }

        /**
         * Notifies the host that the given disk content became the saved baseline, so it can remember format details
         * to reproduce on the next write.
         *
         * @param disk accepted disk content
         */
        default void baselineChanged(C disk) {
        }

        /**
         * Creates an original-content snapshot.
         *
         * @param id document identity
         * @param uri document location
         * @param version content revision
         * @param languageId language identity
         * @param content snapshot content
         * @return new snapshot
         */
        S snapshot(DocumentId id, DocumentUri uri, DocumentVersion version, String languageId, C content);

        /**
         * Creates a copy of a snapshot with another revision and content, retaining its other metadata.
         *
         * @param snapshot template snapshot
         * @param version new revision
         * @param content new content
         * @return revised snapshot
         */
        S revise(S snapshot, DocumentVersion version, C content);

        /**
         * Narrows a store snapshot to this host's snapshot type.
         *
         * @param snapshot any snapshot, or null
         * @return the snapshot, or null when it is null or carries another content kind
         */
        @Nullable
        S cast(@Nullable DocumentSnapshot snapshot);

        /**
         * Extracts the content of a snapshot.
         *
         * @param snapshot snapshot of this host's type
         * @return snapshot content
         */
        C content(S snapshot);

        /**
         * Presents an unresolved conflict between unsaved in-memory content and changed disk content. The
         * presentation resolves it through {@link EditorFileBacking#resolveExternalChange(boolean)}. Called again with
         * newer disk content while still shown.
         *
         * @param disk current disk content
         */
        void showExternalChange(C disk);

        /**
         * Dismisses any external-change presentation.
         */
        void closeExternalChange();

        /**
         * Reports that disk content could not be read while resolving an external change.
         */
        default void externalChangeReadFailed() {
        }

        /**
         * Notifies the host that the backing file location changed. Called from any thread.
         */
        default void relocated() {
        }
    }

    /**
     * Creates a backing for a file without reading it.
     *
     * @param documentId authoritative logical identity supplied by the editor owner
     * @param filePath backing file
     * @param languageId language identity used for snapshots
     * @param host content-specific operations
     * @throws NullPointerException if any argument is {@code null}
     */
    public EditorFileBacking(DocumentId documentId, Path filePath, String languageId, Host<C, S> host) {
        this.documentId = Objects.requireNonNull(documentId, "documentId");
        this.filePath = Objects.requireNonNull(filePath, "filePath");
        this.languageId = Objects.requireNonNull(languageId, "languageId");
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Creates a factory for daemon threads with a numbered name prefix.
     *
     * @param prefix prefix for incrementally numbered daemon thread names
     * @return factory that appends an increasing counter to the prefix
     */
    private static ThreadFactory namedThreadFactory(String prefix) {
        var counter = new AtomicInteger();
        return runnable -> {
            var thread = new Thread(runnable, prefix + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }

    /**
     * Reads the initial content into the host. Missing or unreadable files load an empty fallback supplied by
     * the caller; an unreadable file leaves the backing in the error state so it is never overwritten.
     *
     * @param emptyContent content used when the file is missing or unreadable
     * @return whether the file was read, including an empty file
     */
    public boolean load(C emptyContent) {
        Objects.requireNonNull(emptyContent, "emptyContent");
        boolean loaded = false;
        try {
            if (Files.exists(filePath)) {
                C content = host.read(filePath);
                host.replaceContent(content);
                rememberSavedDiskContent(content);
                loaded = true;
            } else {
                host.replaceContent(emptyContent);
                rememberSavedDiskContent(emptyContent);
            }
        } catch (IOException exception) {
            Railroad.LOGGER.error("Failed to read file {}", filePath, exception);
            host.replaceContent(emptyContent);
            rememberSavedDiskContent(emptyContent);
        }

        initialContentLoaded = loaded;
        backingReadFailed = !loaded;
        setSaveState(loaded ? EditorSaveState.CLEAN : EditorSaveState.ERROR);
        pendingSnapshot.set(captureSnapshot());
        return loaded;
    }

    /**
     * Starts watching the backing file for external modification, deletion and recreation.
     */
    public void startWatching() {
        Path watchedPath = filePath;
        Path parent = watchedPath.getParent();
        if (parent == null)
            return;

        try {
            WatchService newWatchService = parent.getFileSystem().newWatchService();
            parent.register(newWatchService,
                StandardWatchEventKinds.ENTRY_MODIFY,
                StandardWatchEventKinds.ENTRY_DELETE,
                StandardWatchEventKinds.ENTRY_CREATE);
            watchService = newWatchService;
            watcherExecutor.submit(() -> watchLoop(newWatchService, watchedPath));
        } catch (IOException exception) {
            Railroad.LOGGER.error("Failed to start watch service for {}", watchedPath, exception);
        }
    }

    /**
     * Returns the monitor guarding persistence state. Hosts hold it for edits that must not interleave with saves.
     *
     * @return persistence lock
     */
    public Object lock() {
        return lock;
    }

    @Override
    public DocumentId getDocumentId() {
        return documentId;
    }

    @Override
    public Path getFilePath() {
        return filePath;
    }

    /**
     * Returns the language identity used for snapshots.
     *
     * @return language identity
     */
    public String languageId() {
        return languageId;
    }

    /**
     * Returns the associated project store.
     *
     * @return store, or {@code null} before initialization
     */
    public @Nullable DocumentStore documentStore() {
        return documentStore;
    }

    @Override
    public S captureSnapshot() {
        DocumentUri uri = DocumentUri.fromPath(filePath);
        return host.snapshot(documentId, uri, new DocumentVersion(editVersion.get()), languageId, host.content());
    }

    /**
     * Returns the snapshot of the latest in-memory content, which the next save persists.
     *
     * @return latest captured snapshot
     */
    public S pendingSnapshot() {
        finishContentChange();
        return pendingSnapshot.get();
    }

    /**
     * Records a change of the in-memory content: advances the edit version, publishes an overlay and marks the
     * content dirty. Changes made while the backing replaces content only advance the version.
     */
    public void contentChanged() {
        contentChanging = false;
        advanceEditVersion();
        DocumentStore store = documentStore;
        S snapshot = captureSnapshot();
        pendingSnapshot.set(snapshot);
        if (!applyingExternalContent) {
            if (store != null) {
                store.publishOverlay(snapshot);
            }

            setSaveState(EditorSaveState.DIRTY);
        }
    }

    /**
     * Records a change whose content the host is still preparing, marking the content dirty immediately. The host calls
     * {@link #finishContentChange()} once the content is ready. If the backing needs it earlier, {@link Host#content()}
     * must wait for it.
     */
    public void contentChanging() {
        advanceEditVersion();
        contentChanging = true;
        setSaveState(EditorSaveState.DIRTY);
    }

    /**
     * Completes a change announced by {@link #contentChanging()} as described by {@link #contentChanged()}. Does
     * nothing
     * if it was already completed.
     */
    public void finishContentChange() {
        if (contentChanging) {
            contentChanged();
        }
    }

    private void advanceEditVersion() {
        discardChangesOnClose = false;
        DocumentStore store = documentStore;
        if (store != null) {
            store.latestVersion(documentId).ifPresent(version -> editVersion.accumulateAndGet(version.value(),
                Math::max));
        }

        editVersion.incrementAndGet();
    }

    /**
     * Schedules an autosave of a snapshot after the save delay, replacing any pending autosave, unless the snapshot's
     * revision is already saved.
     *
     * @param snapshot content to persist
     */
    public void requestAutosave(S snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.version().value() != savedVersion.get()) {
            scheduleSave(snapshot);
        }
    }

    @Override
    public boolean isInitialContentLoaded() {
        return initialContentLoaded;
    }

    @Override
    public void restoreSavedVersion(DocumentVersion version) {
        Objects.requireNonNull(version, "version");
        editVersion.set(version.value());
        savedVersion.set(version.value());
        pendingSnapshot.set(captureSnapshot());
    }

    @Override
    public void restoreOverlay(DocumentSnapshot overlay, @Nullable DocumentVersion backingVersion, boolean stale) {
        Objects.requireNonNull(overlay, "snapshot");
        if (!documentId.equals(overlay.id()))
            throw new IllegalArgumentException("Overlay belongs to another document");

        S snapshot = host.cast(overlay);
        if (snapshot == null)
            throw new IllegalArgumentException("Overlay carries another content kind");

        replaceContent(host.content(snapshot));
        editVersion.set(snapshot.version().value());
        savedVersion.set(backingVersion == null ? -1 : backingVersion.value());
        pendingSnapshot.set(snapshot);
        setSaveState(backingReadFailed
            ? EditorSaveState.ERROR
            : snapshot.version().equals(backingVersion) && matchesLastSaved(host.content(snapshot))
                ? EditorSaveState.CLEAN
                : EditorSaveState.DIRTY);
        if (stale && !backingReadFailed) {
            pendingExternalContent = lastSavedContent.get();
            Path restoredPath = filePath;
            Platform.runLater(() -> processExternalChange(restoredPath));
        }
    }

    @Override
    public void setDocumentStore(DocumentStore documentStore) {
        this.documentStore = Objects.requireNonNull(documentStore, "documentStore");
    }

    @Override
    public boolean isEditorClosed() {
        return closed;
    }

    @Override
    public void closeRetainingDraft() {
        synchronized (lock) {
            retainDraftOnClose = true;
            close();
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed)
                return;

            finishContentChange();
            cancelPendingSave();
            if (!discardChangesOnClose && !retainDraftOnClose) {
                if (!persistSnapshot(pendingSnapshot.get()))
                    return;
            }

            if (!retainDraftOnClose) {
                DocumentStore store = documentStore;
                DocumentState state = store == null ? null : store.state(documentId).orElse(null);
                if (state != null && state.overlay() != null) {
                    store.removeOverlay(documentId, state.overlay().version());
                }
            }

            closed = true;
        }

        JavaFXUtils.runOnApplicationThread(this::closeExternalChange);
        watcherExecutor.shutdownNow();
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException _) {
            }
        }
    }

    private void cancelPendingSave() {
        if (pendingSaveTask != null) {
            pendingSaveTask.cancel(false);
            pendingSaveTask = null;
        }
    }

    private void scheduleSave(S snapshot) {
        synchronized (lock) {
            if (closed)
                return;

            if (pendingSaveTask != null) {
                pendingSaveTask.cancel(false);
            }

            pendingSaveTask = SAVE_EXECUTOR.schedule(() -> {
                synchronized (lock) {
                    if (closed)
                        return;

                    persistSnapshot(snapshot);
                }
            }, SAVE_DELAY.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    private boolean persistSnapshot(S savedSnapshot) {
        if (backingReadFailed) {
            updateAfterSave(editVersion.get(), EditorSaveState.ERROR);
            return false;
        }

        if (savedSnapshot == null)
            return true;

        C content = host.content(savedSnapshot);
        long snapshotVersion = savedSnapshot.version().value();
        if (snapshotVersion < savedVersion.get())
            return true;

        if (pendingExternalContent != null)
            return false;

        if (backingFileMissing) {
            updateAfterSave(snapshotVersion, EditorSaveState.ERROR);
            Railroad.LOGGER.warn("Not saving {} because its backing file was deleted", filePath);
            return false;
        }

        try {
            if (Files.exists(filePath)) {
                C disk = host.read(filePath);
                if (!host.same(disk, lastSavedContent.get())) {
                    queueExternalChange(disk);
                    return false;
                }
            } else {
                backingFileMissing = true;
                updateAfterSave(snapshotVersion, EditorSaveState.ERROR);
                return false;
            }
        } catch (IOException exception) {
            updateAfterSave(snapshotVersion, EditorSaveState.ERROR);
            Railroad.LOGGER.error("Failed to check file before saving {}", filePath, exception);
            return false;
        }

        if (matchesLastSaved(content)) {
            savedVersion.set(snapshotVersion);
            acknowledgeSavedSnapshot(savedSnapshot);
            updateAfterSave(snapshotVersion, EditorSaveState.CLEAN);
            return true;
        }

        updateForVersion(snapshotVersion, EditorSaveState.SAVING);
        try {
            Path parent = filePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            lastSavedContent.set(host.write(filePath, content));
            savedVersion.set(snapshotVersion);
            acknowledgeSavedSnapshot(savedSnapshot);
            updateAfterSave(snapshotVersion, EditorSaveState.CLEAN);
            Railroad.EVENT_BUS.publish(new DocumentEvent(document(), DocumentEvent.EventType.SAVED));
            return true;
        } catch (IOException | RuntimeException exception) {
            updateAfterSave(snapshotVersion, EditorSaveState.ERROR);
            Railroad.LOGGER.error("Failed to write file {}", filePath, exception);
            return false;
        }
    }

    private void acknowledgeSavedSnapshot(S savedSnapshot) {
        DocumentStore store = documentStore;
        if (store == null)
            return;

        for (int attempt = 0; attempt < 3; attempt++) {
            DocumentState state = store.state(savedSnapshot.id()).orElse(null);
            S overlay = state == null ? null : host.cast(state.overlay());
            if (state == null || state.backing() == null || state.isStale() || overlay == null
                || !savedSnapshot.version().isAfter(state.backing().version()))
                return;

            try {
                if (overlay.version().equals(savedSnapshot.version())) {
                    if (!host.same(host.content(overlay), host.content(savedSnapshot)))
                        return;

                    store.commitOverlay(savedSnapshot.id(), state.backing().version(), overlay.version());
                } else if (overlay.version().isAfter(savedSnapshot.version())) {
                    store.acknowledgeSavedRevision(savedSnapshot.id(), state.backing().version(), overlay.version(),
                        savedSnapshot);
                }

                return;
            } catch (IllegalStateException exception) {
                Railroad.LOGGER.debug("Retrying save acknowledgement for {} because the document state changed",
                    savedSnapshot.id(), exception);
            }
        }
    }

    @Override
    public boolean saveNow() {
        synchronized (lock) {
            if (closed)
                return saveState() == EditorSaveState.CLEAN;

            host.beforeSave();
            finishContentChange();
            cancelPendingSave();
            S snapshot = captureSnapshot();
            pendingSnapshot.set(snapshot);
            return persistSnapshot(snapshot);
        }
    }

    /**
     * Writes the current content to a new path and makes it the backing file. Attached backings reject a different
     * path; their owner must finalize identity and store state through {@link #saveAs(Path, Consumer)}.
     *
     * @param newPath destination file
     * @param rebindIdentity owner callback run after the write and before the backing switches paths
     * @return true when writing, rebinding, and updating the backing succeed
     * @throws NullPointerException if either argument is {@code null}
     */
    public boolean saveAs(Path newPath, Runnable rebindIdentity) {
        Objects.requireNonNull(rebindIdentity, "rebindIdentity");
        Objects.requireNonNull(newPath, "newPath");
        if (documentStore != null
            && !filePath.toAbsolutePath().normalize().equals(newPath.toAbsolutePath().normalize())) {
            Railroad.LOGGER.warn("Use the document owner's Save As transition for attached editor {}", filePath);
            return false;
        }

        return saveAs(newPath, _ -> rebindIdentity.run());
    }

    /**
     * {@inheritDoc}
     * <p>
     * A failing finalizer retains the original location and saved baseline. Once finalization succeeds, failures in
     * watcher, presentation, or event updates are logged separately and do not change the successful result.
     */
    @Override
    public boolean saveAs(Path newPath, Consumer<? super DocumentSnapshot> finalizeSave) {
        Objects.requireNonNull(finalizeSave, "finalizeSave");
        Path normalizedPath = Objects.requireNonNull(newPath, "New path cannot be null")
            .toAbsolutePath()
            .normalize();
        synchronized (lock) {
            if (closed)
                return false;

            if (normalizedPath.equals(filePath.toAbsolutePath().normalize()))
                return saveNow();

            host.beforeSave();
            finishContentChange();
            cancelPendingSave();
            C content = host.content();
            long previousEditVersion = editVersion.get();
            S previousPending = pendingSnapshot.get();
            DocumentStore store = documentStore;
            DocumentState state = store == null ? null : store.state(documentId).orElse(null);
            if (state == null && store != null) {
                store.latestVersion(documentId).ifPresent(version -> {
                    if (version.value() >= editVersion.get()) {
                        editVersion.set(version.next().value());
                    }
                });
            }

            S backing = state == null ? null : host.cast(state.backing());
            if (state != null && (state.isStale() || state.backing() == null
                || state.overlay() == null && backing != null
                    && (!host.same(host.content(backing), content)
                        || editVersion.get() != backing.version().value()))) {
                editVersion.set(new DocumentVersion(latestStateVersion(state)).next().value());
                pendingSnapshot.set(captureSnapshot());
            }

            long snapshotVersion = editVersion.get();
            DocumentUri uri = DocumentUri.fromPath(normalizedPath);
            S savedSnapshot = host.snapshot(documentId, uri, new DocumentVersion(snapshotVersion), languageId,
                content);
            updateForVersion(snapshotVersion, EditorSaveState.SAVING);
            C diskContent;
            try {
                Path parent = normalizedPath.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }

                diskContent = host.write(normalizedPath, content);
                finalizeSave.accept(savedSnapshot);
            } catch (IOException | RuntimeException exception) {
                if (editVersion.get() == snapshotVersion) {
                    editVersion.set(previousEditVersion);
                    pendingSnapshot.set(previousPending);
                }

                setSaveState(EditorSaveState.ERROR);
                Railroad.LOGGER.error("Failed to write file {}", normalizedPath, exception);
                return false;
            }

            filePath = normalizedPath;
            backingReadFailed = false;
            pendingExternalContent = null;
            backingFileMissing = false;
            discardChangesOnClose = false;
            lastSavedContent.set(diskContent);
            pendingSnapshot.set(savedSnapshot);
            savedVersion.set(snapshotVersion);
            afterSaveAs("update save state", () -> updateAfterSave(snapshotVersion, EditorSaveState.CLEAN));
            afterSaveAs("notify the editor of its new location", host::relocated);
            afterSaveAs("close the external-change presentation", this::closeExternalChange);
            afterSaveAs("restart the file watcher", this::restartWatching);
            afterSaveAs("publish the save event",
                () -> Railroad.EVENT_BUS.publish(new DocumentEvent(document(), DocumentEvent.EventType.SAVED)));
            return true;
        }
    }

    private void afterSaveAs(String action, Runnable update) {
        try {
            update.run();
        } catch (RuntimeException exception) {
            Railroad.LOGGER.warn("Saved {}, but could not {}", filePath, action, exception);
        }
    }

    @Override
    public void discardChangesOnClose() {
        synchronized (lock) {
            finishContentChange();
            discardChangesOnClose = true;
            cancelPendingSave();
        }
    }

    private void updateForVersion(long version, EditorSaveState state) {
        JavaFXUtils.runOnApplicationThread(() -> {
            if (editVersion.get() == version) {
                setSaveState(state);
            }
        });
    }

    private void updateAfterSave(long version, EditorSaveState currentVersionState) {
        JavaFXUtils.runOnApplicationThread(() -> setSaveState(editVersion.get() == version
            ? currentVersionState
            : EditorSaveState.DIRTY));
    }

    private void setSaveState(EditorSaveState state) {
        saveState.set(state);
    }

    @Override
    public ReadOnlyObjectProperty<EditorSaveState> saveStateProperty() {
        return saveState.getReadOnlyProperty();
    }

    private Document document() {
        return new FileSystemDocument(filePath.getFileName().toString(), filePath, languageId);
    }

    @Override
    public void rebind(Path newPath) {
        Path normalizedPath = Objects.requireNonNull(newPath, "New path cannot be null")
            .toAbsolutePath()
            .normalize();
        if (!Files.isRegularFile(normalizedPath))
            throw new IllegalArgumentException("Invalid editor path: " + normalizedPath);

        synchronized (lock) {
            if (closed)
                return;

            finishContentChange();
            cancelPendingSave();
            filePath = normalizedPath;
            if (documentStore != null) {
                documentStore.relocate(documentId, DocumentUri.fromPath(normalizedPath));
            }

            host.relocated();
            pendingExternalContent = null;
            closeExternalChange();
            backingFileMissing = false;
            C current = host.content();
            C disk = null;
            boolean contentDirty;
            try {
                disk = host.read(normalizedPath);
                contentDirty = !host.equivalent(current, disk);
            } catch (IOException exception) {
                contentDirty = true;
                Railroad.LOGGER.warn("Failed to verify renamed editor file {}", normalizedPath, exception);
            }

            if (contentDirty && editVersion.get() == savedVersion.get()) {
                editVersion.incrementAndGet();
            }

            if (!contentDirty) {
                rememberSavedDiskContent(disk);
                savedVersion.set(editVersion.get());
            }

            setSaveState(contentDirty ? EditorSaveState.DIRTY : EditorSaveState.CLEAN);
            S snapshot = captureSnapshot();
            pendingSnapshot.set(snapshot);
            restartWatching();
            if (contentDirty) {
                scheduleSave(snapshot);
            }
        }
    }

    @Override
    public void markBackingFileDeleted() {
        synchronized (lock) {
            if (closed)
                return;

            finishContentChange();
            backingFileMissing = true;
            pendingExternalContent = null;
            closeExternalChange();
            if (editVersion.get() == savedVersion.get()) {
                editVersion.incrementAndGet();
            }

            DocumentStore store = documentStore;
            DocumentState state = store != null ? store.state(documentId).orElse(null) : null;
            S overlay = state == null ? null : host.cast(state.overlay());
            if (overlay != null && host.same(host.content(overlay), host.content())) {
                editVersion.accumulateAndGet(overlay.version().value(), Math::max);
            }

            if (state != null && state.backing() != null && state.overlay() == null) {
                editVersion.accumulateAndGet(state.backing().version().next().value(), Math::max);
            }

            setSaveState(EditorSaveState.ERROR);
            S snapshot = captureSnapshot();
            pendingSnapshot.set(snapshot);
            if (state != null && state.backing() != null) {
                if (state.overlay() == null) {
                    store.publishOverlay(snapshot);
                }

                store.removeBacking(documentId, state.backing().version());
            }

            cancelPendingSave();
        }
    }

    @Override
    public boolean isBackingFileMissing() {
        return backingFileMissing;
    }

    private void restartWatching() {
        WatchService previousWatchService = watchService;
        watchService = null;
        if (previousWatchService != null) {
            try {
                previousWatchService.close();
            } catch (IOException exception) {
                Railroad.LOGGER.warn("Failed to stop watcher for {}", filePath, exception);
            }
        }

        startWatching();
    }

    private void watchLoop(WatchService activeWatchService, Path watchedPath) {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                WatchKey key = activeWatchService.take();
                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW)
                        continue;

                    Path changed = (Path) event.context();
                    if (changed != null && changed.equals(watchedPath.getFileName())) {
                        handleExternalChange(watchedPath);
                    }
                }

                if (!key.reset())
                    break;
            }
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        } catch (ClosedWatchServiceException _) {
        }
    }

    private void handleExternalChange(Path watchedPath) {
        synchronized (lock) {
            if (closed || !filePath.equals(watchedPath))
                return;

            try {
                if (!Files.exists(watchedPath)) {
                    backingFileMissing = true;
                    Platform.runLater(() -> {
                        if (filePath.equals(watchedPath) && !Files.exists(watchedPath)) {
                            markBackingFileDeleted();
                        }
                    });

                    return;
                }

                C disk = host.read(watchedPath);
                boolean wasMissing = backingFileMissing;
                backingFileMissing = false;
                if (wasMissing || pendingExternalContent != null || !host.same(disk, lastSavedContent.get())) {
                    queueExternalChange(disk);
                }
            } catch (IOException exception) {
                Railroad.LOGGER.error("Failed to reload file {}", watchedPath, exception);
            }
        }
    }

    private void queueExternalChange(C disk) {
        if (pendingExternalContent != null && host.same(disk, pendingExternalContent))
            return;

        boolean alreadyQueued = pendingExternalContent != null;
        pendingExternalContent = disk;
        cancelPendingSave();
        if (!alreadyQueued || displayedExternalContent != null) {
            Path changedPath = filePath;
            Platform.runLater(() -> processExternalChange(changedPath));
        }
    }

    private void processExternalChange(Path changedPath) {
        synchronized (lock) {
            if (closed || !filePath.equals(changedPath) || pendingExternalContent == null)
                return;

            finishContentChange();
            C disk = pendingExternalContent;
            boolean matchesEditor = host.same(disk, host.content());
            if (matchesEditor || (!hasUnsavedChanges() && displayedExternalContent == null)) {
                if (matchesEditor && documentStore != null
                    && documentStore.state(documentId).map(state -> state.overlay() != null).orElse(false)) {
                    publishExternalBacking(disk);
                }

                reloadExternalContent(disk, null);
            } else {
                publishExternalBacking(disk);
                setSaveState(EditorSaveState.DIRTY);
                displayedExternalContent = disk;
                host.showExternalChange(disk);
            }
        }
    }

    private long latestDocumentVersion() {
        DocumentStore store = documentStore;
        return Math.max(editVersion.get(), store == null
            ? 0
            : store.latestVersion(documentId).map(DocumentVersion::value).orElse(0L));
    }

    private long latestStateVersion(DocumentState state) {
        long latestVersion = latestDocumentVersion();
        if (state.backing() != null) {
            latestVersion = Math.max(latestVersion, state.backing().version().value());
        }

        if (state.overlay() != null) {
            latestVersion = Math.max(latestVersion, state.overlay().version().value());
        }

        return latestVersion;
    }

    private void publishExternalBacking(C disk) {
        DocumentStore store = documentStore;
        if (store == null)
            return;

        DocumentState state = store.state(documentId).orElse(null);
        S backing = state == null ? null : host.cast(state.backing());
        if (backing != null && host.same(disk, host.content(backing)))
            return;

        long latestVersion = state == null ? latestDocumentVersion() : latestStateVersion(state);
        DocumentVersion externalVersion = new DocumentVersion(latestVersion).next();
        DocumentUri uri = DocumentUri.fromPath(filePath);
        store.publishBacking(host.snapshot(documentId, uri, externalVersion, languageId, disk));
        editVersion.accumulateAndGet(externalVersion.value(), Math::max);
    }

    @Override
    public boolean hasPendingExternalChange() {
        synchronized (lock) {
            return pendingExternalContent != null;
        }
    }

    /**
     * Resolves a presented external change, either reloading the disk content or keeping and saving the in-memory
     * content. A choice only applies to the disk content that was presented; newer disk content is presented again.
     *
     * @param reload whether to replace the in-memory content with the disk content
     */
    public void resolveExternalChange(boolean reload) {
        synchronized (lock) {
            if (closed || pendingExternalContent == null)
                return;

            finishContentChange();
            try {
                C disk = host.read(filePath);
                backingReadFailed = false;
                if (displayedExternalContent == null || !host.same(disk, displayedExternalContent)) {
                    pendingExternalContent = disk;
                    publishExternalBacking(disk);
                    displayedExternalContent = disk;
                    host.showExternalChange(disk);
                    return;
                }

                DocumentStore store = documentStore;
                DocumentState state = store != null ? store.state(documentId).orElse(null) : null;
                if (reload) {
                    S restoredBacking = null;
                    S backing = state == null ? null : host.cast(state.backing());
                    if (backing != null && state.overlay() != null) {
                        long latestVersion = Math.max(latestDocumentVersion(),
                            Math.max(backing.version().value(), state.overlay().version().value()));
                        restoredBacking = host.revise(backing, new DocumentVersion(latestVersion).next(), disk);
                        store.discardOverlay(documentId, backing.version(), state.overlay().version(),
                            restoredBacking);
                    }

                    reloadExternalContent(disk, restoredBacking);
                } else {
                    if (state != null && state.backing() != null && state.overlay() != null) {
                        long latestVersion = Math.max(latestDocumentVersion(),
                            Math.max(state.backing().version().value(), state.overlay().version().value()));
                        DocumentVersion reconciledVersion = new DocumentVersion(latestVersion).next();
                        S localSnapshot = captureSnapshot();
                        S reconciledOverlay = host.revise(localSnapshot, reconciledVersion,
                            host.content(localSnapshot));
                        store.reconcileOverlay(documentId, state.backing().version(), state.overlay().version(),
                            reconciledOverlay);
                        editVersion.set(reconciledVersion.value());
                        pendingSnapshot.set(reconciledOverlay);
                    }

                    rememberSavedDiskContent(disk);
                    pendingExternalContent = null;
                    closeExternalChange();
                    saveNow();
                }
            } catch (IOException exception) {
                Railroad.LOGGER.error("Failed to resolve external change for {}", filePath, exception);
                if (Files.notExists(filePath)) {
                    markBackingFileDeleted();
                } else {
                    host.externalChangeReadFailed();
                }
            }
        }
    }

    private void reloadExternalContent(C disk, @Nullable S restoredBacking) {
        backingReadFailed = false;
        cancelPendingSave();
        DocumentStore store = documentStore;
        DocumentState state = store != null ? store.state(documentId).orElse(null) : null;
        S backing = state == null ? null : host.cast(state.backing());
        if (restoredBacking == null && backing != null && state.overlay() != null
            && host.same(host.content(backing), disk) && host.same(host.content(), disk)) {
            long latestVersion = Math.max(latestDocumentVersion(),
                Math.max(backing.version().value(), state.overlay().version().value()));
            restoredBacking = host.revise(backing, new DocumentVersion(latestVersion).next(), disk);
            store.discardOverlay(documentId, backing.version(), state.overlay().version(), restoredBacking);
        }

        boolean cleanReload = restoredBacking == null && !hasUnsavedChanges()
            && (state == null || state.overlay() == null);
        if (cleanReload && backing != null && host.same(host.content(backing), disk)
            && backing.uri().equals(DocumentUri.fromPath(filePath))) {
            restoredBacking = backing;
            cleanReload = false;
        }

        if (!host.same(host.content(), disk)) {
            replaceContent(disk);
            if (cleanReload && state != null && state.backing() != null) {
                editVersion.accumulateAndGet(state.backing().version().next().value(), Math::max);
            }
        }

        if (restoredBacking != null && !host.same(host.content(restoredBacking), host.content())) {
            editVersion.set(new DocumentVersion(latestDocumentVersion()).next().value());
            restoredBacking = captureSnapshot();
            if (store != null) {
                store.publishBacking(restoredBacking);
            }
        } else if (restoredBacking != null) {
            editVersion.set(restoredBacking.version().value());
        }

        S snapshot = restoredBacking != null ? restoredBacking : captureSnapshot();
        if (cleanReload && store != null) {
            store.publishBacking(snapshot);
        }

        rememberSavedDiskContent(disk);
        pendingSnapshot.set(snapshot);
        pendingExternalContent = null;
        backingFileMissing = false;
        savedVersion.set(editVersion.get());
        setSaveState(EditorSaveState.CLEAN);
        closeExternalChange();
    }

    private void replaceContent(C content) {
        applyingExternalContent = true;
        try {
            host.replaceContent(content);
        } finally {
            applyingExternalContent = false;
        }
    }

    private void closeExternalChange() {
        displayedExternalContent = null;
        host.closeExternalChange();
    }

    private boolean hasUnsavedChanges() {
        return editVersion.get() != savedVersion.get();
    }

    private void rememberSavedDiskContent(C disk) {
        lastSavedContent.set(disk);
        host.baselineChanged(disk);
    }

    private boolean matchesLastSaved(C content) {
        return host.equivalent(content, lastSavedContent.get());
    }
}
