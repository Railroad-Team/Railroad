package dev.railroadide.railroad.ide.ui.editor;

import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.document.api.DocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.DocumentStore;
import dev.railroadide.railroad.ide.sst.document.api.DocumentVersion;
import javafx.beans.property.ReadOnlyObjectProperty;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Content-independent lifecycle of an editor whose document is backed by a file: saving, store publication, external
 * changes, relocation and closure. Editor tabs depend only on this contract, so text and binary editors share it.
 * <p>
 * {@link EditorFileBacking} implements the contract for any content type; editors either expose it directly or
 * delegate to it.
 */
public interface FileBackedEditor extends AutoCloseable {
    /**
     * Returns the logical document identity shared with the editor tab and document store.
     *
     * @return stable document identity
     */
    DocumentId getDocumentId();

    /**
     * Returns the current backing-file location.
     *
     * @return normalized backing path
     */
    Path getFilePath();

    /**
     * Captures the current in-memory content as an immutable snapshot at the current edit version.
     *
     * @return current content revision
     */
    DocumentSnapshot captureSnapshot();

    /**
     * Reports whether construction successfully read the initial content from the backing file.
     *
     * @return true if the initial read succeeded, including an empty file
     */
    boolean isInitialContentLoaded();

    /**
     * Restores the revision assigned to the initially loaded, saved content. Call before attaching the store.
     *
     * @param version saved backing revision assigned to the loaded content
     */
    void restoreSavedVersion(DocumentVersion version);

    /**
     * Recovers a retained draft during initialization without treating restoration as a user edit.
     *
     * @param snapshot retained overlay of this document
     * @param backingVersion current backing revision, or null when backing is absent
     * @param stale whether the draft needs resolution against that baseline
     * @throws IllegalArgumentException if the overlay belongs to another document or carries another content kind
     */
    void restoreOverlay(DocumentSnapshot snapshot, @Nullable DocumentVersion backingVersion, boolean stale);

    /**
     * Associates the editor with the store that already contains its initial backing snapshot.
     *
     * @param documentStore project store owning this document
     */
    void setDocumentStore(DocumentStore documentStore);

    /**
     * Exposes the relationship between the in-memory content and the backing file.
     *
     * @return read-only observable save state
     */
    ReadOnlyObjectProperty<EditorSaveState> saveStateProperty();

    /**
     * Returns the current save state.
     *
     * @return current save state
     */
    default EditorSaveState saveState() {
        return saveStateProperty().get();
    }

    /**
     * Immediately writes the current content, bypassing any autosave delay.
     *
     * @return true when persistence succeeds, or when an already closed editor is clean
     */
    boolean saveNow();

    /**
     * Writes a new destination and lets its owner finalize identity and store state with the exact persisted snapshot
     * before the editor adopts the new location.
     *
     * @param newPath destination file
     * @param finalizeSave owner transition, including any rollback of identity on failure
     * @return whether persistence and finalization succeeded
     */
    boolean saveAs(Path newPath, Consumer<? super DocumentSnapshot> finalizeSave);

    /**
     * Prevents closure from retrying a save after the user explicitly chose to discard changes.
     */
    void discardChangesOnClose();

    /**
     * Saves pending changes unless discarded, then releases the editor. The editor stays open when saving fails.
     */
    @Override
    void close();

    /**
     * Releases a forcibly removed editor without saving or discarding its published overlay, so reopening the document
     * can recover the draft from the store.
     */
    void closeRetainingDraft();

    /**
     * Reports whether the editor has completed its close transition.
     *
     * @return whether the editor is closed
     */
    boolean isEditorClosed();

    /**
     * Checks whether a disk change awaits resolution against the in-memory content.
     *
     * @return true when an external change is pending
     */
    boolean hasPendingExternalChange();

    /**
     * Rebinds the editor after its backing file was moved or renamed, keeping the in-memory content.
     *
     * @param newPath new backing-file path
     * @throws IllegalArgumentException if the path is not a regular file
     */
    void rebind(Path newPath);

    /**
     * Marks a deleted backing file without discarding the in-memory content.
     */
    void markBackingFileDeleted();

    /**
     * Reports whether file watching or saving has detected a missing backing file.
     *
     * @return true when the backing file is marked missing
     */
    boolean isBackingFileMissing();
}
