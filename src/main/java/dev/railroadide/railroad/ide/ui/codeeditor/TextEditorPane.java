package dev.railroadide.railroad.ide.ui.codeeditor;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.sst.document.api.*;
import dev.railroadide.railroad.ide.ui.editor.EditorFileBacking;
import dev.railroadide.railroad.ide.ui.editor.EditorSaveState;
import dev.railroadide.railroad.ide.ui.editor.FileBackedEditor;
import dev.railroadide.railroad.plugin.defaults.FileSystemDocument;
import dev.railroadide.railroad.plugin.spi.dto.Document;
import dev.railroadide.railroad.plugin.spi.editor.*;
import dev.railroadide.railroad.plugin.spi.events.DocumentEvent;
import dev.railroadide.railroad.plugin.spi.events.DocumentModifiedEvent;
import dev.railroadide.railroad.settings.IndentMode;
import dev.railroadide.railroad.settings.Settings;
import dev.railroadide.railroad.utility.ShutdownHooks;
import dev.railroadide.railroad.utility.javafx.JavaFXUtils;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.event.EventHandler;
import javafx.event.EventType;
import javafx.scene.control.IndexRange;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Font;
import javafx.util.Pair;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.PlainTextChange;
import org.jspecify.annotations.Nullable;
import org.reactfx.Subscription;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Comparator;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.beans.InvalidationListener;
import java.util.Collection;
import org.fxmisc.richtext.MultiChangeBuilder;

/**
 * Edits a file with observable save state, autosaving, and external-file change handling.
 */
@Slf4j
public class TextEditorPane extends CodeArea implements FileBackedEditor {
    private static final int[] FONT_SIZES = {6, 8, 10, 12, 14, 16, 18, 20, 24, 26, 28, 30, 36, 40, 48, 56, 60};

    private static final Duration CHANGE_DEBOUNCE = Duration.ofMillis(150);

    @Getter
    protected final String languageId;

    @Getter
    private final EditorGutter gutter;

    private final EditorFileBacking<String, TextDocumentSnapshot> fileBacking;
    private volatile String lineSeparator = "\n";
    private Subscription changeSubscription;
    private @Nullable Runnable revealAction;
    private Subscription dirtySubscription;
    private final ShutdownHooks.Registration shutdownRegistration;
    private final BiConsumer<Integer, Integer> tabWidthListener = (_, _) -> applyEditorStyles();
    private final BiConsumer<String, String> fontFamilyListener = (_, _) -> applyEditorStyles();
    private final ReadOnlyBooleanWrapper dirty = new ReadOnlyBooleanWrapper(this, "dirty");
    private final ReadOnlyBooleanWrapper saving = new ReadOnlyBooleanWrapper(this, "saving");
    private final ReadOnlyBooleanWrapper saved = new ReadOnlyBooleanWrapper(this, "saved");
    private final ReadOnlyBooleanWrapper saveFailed = new ReadOnlyBooleanWrapper(this, "saveFailed");
    private final AtomicBoolean released = new AtomicBoolean();
    private final EventHandler<MouseEvent> detachedPressForwarder = this::forwardFromDetachedPressTarget;
    private @Nullable Node pressTarget;
    protected final DocumentId documentId;
    private final TextEditorAccess textEditorAccess = new PublishedTextAccess();
    private final List<EditorSubscription> editorSubscriptions = new CopyOnWriteArrayList<>();
    private volatile SharedUndoHistory sharedUndoHistory;
    private ExternalChangeDialog externalChangeDialog;

    private int fontSizeIndex = 5;
    private TabIndentation tabIndentation;

    /**
     * Adds an unmanaged visual overlay without changing the document.
     *
     * @param overlay node drawn over the editor
     */
    public void addFoldOverlay(Node overlay) {
        getChildren().add(overlay);
    }

    /**
     * Removes a previously added fold overlay.
     *
     * @param overlay node previously passed to {@link #addFoldOverlay(Node)}
     */
    public void removeFoldOverlay(Node overlay) {
        getChildren().remove(overlay);
    }

    /**
     * Sets the action that makes this editor visible before search or navigation moves to a location in it.
     * A view that can hide its editor uses this to show it again.
     *
     * @param revealAction action run on the JavaFX thread, or null when the editor is never hidden
     */
    public void setRevealAction(@Nullable Runnable revealAction) {
        this.revealAction = revealAction;
    }

    private void makeVisible() {
        if (revealAction != null) {
            revealAction.run();
        }
    }

    /**
     * Reveals and highlights a suspended debugger location on the JavaFX thread.
     *
     * @param line one-based source line; out-of-range lines are ignored
     */
    public void showExecutionLine(int line) {
        clearExecutionLine();
        if (isEditorClosed() || line < 1 || line > getParagraphs().size())
            return;

        makeVisible();
        int paragraph = line - 1;
        // Unfold enclosing regions so the execution location is actually visible.
        for (int index = 0; index <= paragraph; index++) {
            if (isFolded(index)) {
                unfoldParagraphs(Math.max(0, index - 1));
            }
        }

        List<String> styles = new ArrayList<>(getParagraph(paragraph).getParagraphStyle());
        styles.add("debug-execution-line");
        setParagraphStyle(paragraph, styles);
        moveTo(paragraph, 0);
        requestFollowCaret();
        requestFocus();
    }

    /**
     * Selects a range, unfolding regions that hide it, and scrolls it into view without taking focus.
     * Call on the JavaFX thread.
     *
     * @param anchor selection anchor offset
     * @param caret caret offset
     * @throws IndexOutOfBoundsException if either offset lies outside the document
     */
    public void showSelection(int anchor, int caret) {
        if (anchor < 0 || caret < 0 || anchor > getLength() || caret > getLength())
            throw new IndexOutOfBoundsException("Selection lies outside the document");

        makeVisible();
        int lastParagraph = offsetToPosition(Math.max(anchor, caret), Bias.Forward).getMajor();
        for (int paragraph = 0; paragraph <= lastParagraph; paragraph++) {
            if (isFolded(paragraph)) {
                unfoldParagraphs(Math.max(0, paragraph - 1));
            }
        }

        selectRange(anchor, caret);
        requestFollowCaret();
    }

    /**
     * Clears debugger highlighting without changing the caret or other paragraph styles.
     */
    public void clearExecutionLine() {
        for (int index = 0; index < getParagraphs().size(); index++) {
            List<String> styles = new ArrayList<>(getParagraph(index).getParagraphStyle());
            if (styles.remove("debug-execution-line")) {
                setParagraphStyle(index, styles);
            }
        }
    }

    /**
     * Creates a file editor, loads its initial contents, and configures saving and file watching.
     *
     * @param documentId authoritative logical identity supplied by the editor owner
     * @param item file to open in the editor
     * @param languageId identifier of the document language
     * @throws NullPointerException if any argument is {@code null}
     */
    public TextEditorPane(DocumentId documentId, Path item, String languageId) {
        this.documentId = Objects.requireNonNull(documentId, "documentId");
        this.languageId = Objects.requireNonNull(languageId, "languageId");
        this.fileBacking = new EditorFileBacking<>(documentId, Objects.requireNonNull(item, "item"), languageId,
            new TextBackingHost());
        ReadOnlyObjectProperty<EditorSaveState> saveState = fileBacking.saveStateProperty();
        dirty.bind(saveState.isNotEqualTo(EditorSaveState.CLEAN));
        saving.bind(saveState.isEqualTo(EditorSaveState.SAVING));
        saved.bind(saveState.isEqualTo(EditorSaveState.CLEAN));
        saveFailed.bind(saveState.isEqualTo(EditorSaveState.ERROR));

        gutter = new EditorGutter(this);
        setMouseOverTextDelay(Duration.ofMillis(500));
        setOnSelectionDropped(this::finishSelectionDrag);
        addEventFilter(MouseEvent.MOUSE_PRESSED, this::trackPressTarget);

        boolean loaded = fileBacking.load("");
        // Loading is not an edit; undoing it would empty the editor and, once saved, the file.
        getUndoManager().forgetHistory();
        if (loaded && !Files.isWritable(item)) {
            setEditable(false);
        }

        configureFontControls();
        configureIndentationBehaviour();
        subscribeToChanges();
        fileBacking.startWatching();

        moveTo(0);
        Platform.runLater(() -> {
            if (!isEditorClosed() && getAnchor() == 0 && getCaretPosition() == 0) {
                scrollToPixel(0, 0);
            }
        });

        shutdownRegistration = ShutdownHooks.registerHook(this::close);
    }

    /**
     * JavaFX sends the rest of a press gesture to the node that was pressed. Restyling a paragraph, for example
     * moving the bracket highlight as the press moves the caret, replaces that paragraph's nodes, so the editor
     * would never see the drag, release or click. Those events are forwarded to the editor instead.
     */
    private void trackPressTarget(MouseEvent event) {
        if (pressTarget != null) {
            pressTarget.removeEventHandler(MouseEvent.ANY, detachedPressForwarder);
        }

        pressTarget = event.getTarget() instanceof Node node && node != this ? node : null;
        if (pressTarget != null) {
            pressTarget.addEventHandler(MouseEvent.ANY, detachedPressForwarder);
        }
    }

    private void forwardFromDetachedPressTarget(MouseEvent event) {
        EventType<? extends MouseEvent> type = event.getEventType();
        if (type != MouseEvent.MOUSE_DRAGGED && type != MouseEvent.MOUSE_RELEASED
            && type != MouseEvent.MOUSE_CLICKED && type != MouseEvent.DRAG_DETECTED)
            return;

        for (Node node = (Node) event.getSource(); node != null; node = node.getParent()) {
            if (node == this)
                return;
        }

        event.consume();
        fireEvent(event.copyFor(this, this));
    }

    private void finishSelectionDrag(MouseEvent event) {
        int position = hit(event.getX(), event.getY()).getInsertionIndex();
        IndexRange selection = getSelection();
        if (selection.getLength() > 0 && position >= selection.getStart() && position <= selection.getEnd()) {
            int anchor = getAnchor();
            int caret = anchor == selection.getStart() ? selection.getEnd() : selection.getStart();
            selectRange(anchor, caret);
        } else {
            moveSelectedText(position);
        }
    }

    /**
     * Captures the current editor content and location for document publication and language features.
     * Call on the JavaFX thread; the returned snapshot remains readable after subsequent edits.
     * Every capture retains the document identity supplied at construction.
     *
     * @return immutable text revision with this editor's stable identity and current edit version
     */
    @Override
    public final TextDocumentSnapshot captureSnapshot() {
        return fileBacking.captureSnapshot();
    }

    /**
     * Returns the logical document identity shared with this editor's tab and document store.
     *
     * @return stable document identity
     */
    @Override
    public final DocumentId getDocumentId() {
        return documentId;
    }

    /**
     * Returns the stable plugin-facing source operations for this editor's lifetime.
     *
     * @return this editor's source capability
     */
    public final TextEditorAccess textEditorAccess() {
        return textEditorAccess;
    }

    /**
     * Coordinates undo and redo of editor changes that belong to an operation spanning several documents.
     * Implementations perform the editor's own step through {@link #getUndoManager()} when they handle a request.
     */
    public interface SharedUndoHistory {
        /**
         * Undoes the operation owning this editor's next undoable change, if any.
         *
         * @param editor editor whose undo was requested
         * @return {@code true} if the request was handled, even when the shared operation was refused
         */
        boolean undo(TextEditorPane editor);

        /**
         * Redoes the operation owning this editor's next redoable change, if any.
         *
         * @param editor editor whose redo was requested
         * @return {@code true} if the request was handled, even when the shared operation was refused
         */
        boolean redo(TextEditorPane editor);
    }

    /**
     * Routes this editor's undo and redo requests through a shared history before its local history.
     * Call on the JavaFX thread.
     *
     * @param history shared history, or {@code null} to use only the local history
     */
    public final void setSharedUndoHistory(SharedUndoHistory history) {
        sharedUndoHistory = history;
    }

    /**
     * Returns the shared history consulted before local undo and redo.
     *
     * @return shared history, or {@code null}
     */
    public final SharedUndoHistory getSharedUndoHistory() {
        return sharedUndoHistory;
    }

    @Override
    public void undo() {
        SharedUndoHistory history = sharedUndoHistory;
        if (history == null || !history.undo(this)) {
            super.undo();
        }
    }

    @Override
    public void redo() {
        SharedUndoHistory history = sharedUndoHistory;
        if (history == null || !history.redo(this)) {
            super.redo();
        }
    }

    private static void requireEditorThread() {
        if (!Platform.isFxApplicationThread())
            throw new IllegalStateException("Text editor operations require the editor UI thread");
    }

    private TextDocumentSnapshot publishedSnapshot() {
        DocumentStore store = fileBacking.documentStore();
        if (isEditorClosed() || store == null)
            return null;

        DocumentSnapshot current = store.current(documentId).orElse(null);
        return current instanceof TextDocumentSnapshot snapshot && snapshot.text().equals(getText())
            && snapshot.uri().equals(DocumentUri.fromPath(getFilePath())) ? snapshot : null;
    }

    private static boolean sameSnapshot(TextDocumentSnapshot first, TextDocumentSnapshot second) {
        return first != null && second != null && first.id().equals(second.id())
            && first.version().equals(second.version()) && first.uri().equals(second.uri())
            && first.languageId().equals(second.languageId()) && first.origin().equals(second.origin())
            && first.encoding().equals(second.encoding()) && first.text().equals(second.text());
    }

    private EditResult validateExpected(TextDocumentSnapshot expected) {
        if (isEditorClosed())
            return EditResult.CLOSED;

        if (expected == null)
            return EditResult.INVALID;

        TextDocumentSnapshot current = publishedSnapshot();
        if (current == null)
            return EditResult.UNAVAILABLE;

        return sameSnapshot(expected, current) ? EditResult.APPLIED : EditResult.STALE;
    }

    private boolean effectivelyEditable() {
        Path path = getFilePath();
        return !isEditorClosed() && isEditable() && (!Files.exists(path) || Files.isWritable(path));
    }

    private EditResult applyReplacements(TextDocumentSnapshot expected, List<TextReplacement> replacements) {
        requireEditorThread();
        synchronized (fileBacking.lock()) {
            EditResult validation = validateExpected(expected);
            if (validation != EditResult.APPLIED)
                return validation;

            if (!effectivelyEditable())
                return EditResult.READ_ONLY;

            if (replacements == null || replacements.stream().anyMatch(Objects::isNull))
                return EditResult.INVALID;

            List<TextReplacement> ordered = new ArrayList<>(replacements);
            ordered.sort(Comparator.comparingInt(edit -> edit.range().start));
            int previousStart = -1;
            int previousEnd = -1;
            for (TextReplacement edit : ordered) {
                TextRange range = edit.range();
                if (range.end > expected.text().length() || range.start < previousEnd
                    || range.start == previousStart)
                    return EditResult.INVALID;

                previousStart = range.start;
                previousEnd = range.end;
            }

            if (ordered.isEmpty())
                return EditResult.APPLIED;

            MultiChangeBuilder<Collection<String>, String, Collection<String>> changes = createMultiChange(
                ordered.size());
            for (TextReplacement edit : ordered) {
                TextRange range = edit.range();
                if (!edit.text().equals(expected.text().substring(range.start, range.end))) {
                    changes.replaceText(range.start, range.end, edit.text());
                }
            }

            if (!changes.hasChanges())
                return EditResult.APPLIED;

            getUndoManager().preventMerge();
            try {
                changes.commit();
            } finally {
                getUndoManager().preventMerge();
            }

            return EditResult.APPLIED;
        }
    }

    private final class PublishedTextAccess implements TextEditorAccess {
        @Override
        public void reveal() {
            requireEditorThread();
            if (isEditorClosed())
                throw new IllegalStateException("Text editor is closed");

            makeVisible();
            requestFollowCaret();
            requestFocus();
        }

        @Override
        public TextDocumentSnapshot snapshot() {
            requireEditorThread();
            synchronized (fileBacking.lock()) {
                TextDocumentSnapshot snapshot = publishedSnapshot();
                if (snapshot == null)
                    throw new IllegalStateException("No reconciled published text is available");

                return snapshot;
            }
        }

        @Override
        public TextSelection selection() {
            requireEditorThread();
            if (isEditorClosed())
                throw new IllegalStateException("Text editor is closed");

            return new TextSelection(getAnchor(), getCaretPosition());
        }

        @Override
        public EditResult selectAndReveal(TextDocumentSnapshot expected, TextSelection selection) {
            requireEditorThread();
            synchronized (fileBacking.lock()) {
                EditResult validation = validateExpected(expected);
                if (validation != EditResult.APPLIED)
                    return validation;

                if (selection == null || selection.anchor() > getLength() || selection.caret() > getLength())
                    return EditResult.INVALID;

                showSelection(selection.anchor(), selection.caret());
                requestFocus();
                return EditResult.APPLIED;
            }
        }

        @Override
        public boolean isEditable() {
            requireEditorThread();
            return effectivelyEditable();
        }

        @Override
        public EditResult replace(TextDocumentSnapshot expected, List<TextReplacement> replacements) {
            return applyReplacements(expected, replacements);
        }

        @Override
        public EditorSubscription observe(Consumer<TextDocumentSnapshot> listener) {
            requireEditorThread();
            Objects.requireNonNull(listener, "listener");
            synchronized (fileBacking.lock()) {
                DocumentStore store = fileBacking.documentStore();
                if (isEditorClosed() || store == null)
                    throw new IllegalStateException("Text editor is closed or not initialized");

                SettledObservation<TextDocumentSnapshot> observation = new SettledObservation<>(listener) {
                    @Override
                    protected TextDocumentSnapshot current() {
                        return publishedSnapshot();
                    }

                    @Override
                    protected boolean unchanged(TextDocumentSnapshot first, TextDocumentSnapshot second) {
                        return sameSnapshot(first, second);
                    }
                };

                observation.detach = store.onChange(observation::schedule)::close;
                editorSubscriptions.add(observation);
                observation.schedule();
                return observation;
            }
        }

        @Override
        public EditorSubscription observeSelection(Consumer<TextSelection> listener) {
            requireEditorThread();
            Objects.requireNonNull(listener, "listener");
            synchronized (fileBacking.lock()) {
                if (isEditorClosed())
                    throw new IllegalStateException("Text editor is closed");

                SettledObservation<TextSelection> observation = new SettledObservation<>(listener) {
                    @Override
                    protected TextSelection current() {
                        return selection();
                    }
                };

                InvalidationListener invalidated = _ -> observation.schedule();
                anchorProperty().addListener(invalidated);
                caretPositionProperty().addListener(invalidated);
                observation.detach = () -> JavaFXUtils.runOnApplicationThread(() -> {
                    anchorProperty().removeListener(invalidated);
                    caretPositionProperty().removeListener(invalidated);
                });

                editorSubscriptions.add(observation);
                observation.schedule();
                return observation;
            }
        }
    }

    private abstract class SettledObservation<T> implements EditorSubscription {
        private final Consumer<T> listener;
        private final AtomicBoolean active = new AtomicBoolean(true);
        private final AtomicBoolean queued = new AtomicBoolean();
        private EditorSubscription detach = () -> {
        };

        private T last;

        private SettledObservation(Consumer<T> listener) {
            this.listener = listener;
        }

        protected abstract T current();

        protected boolean unchanged(T first, T second) {
            return Objects.equals(first, second);
        }

        private void schedule() {
            if (!active.get() || !queued.compareAndSet(false, true))
                return;

            Platform.runLater(() -> {
                synchronized (fileBacking.lock()) {
                    queued.set(false);
                    if (!active.get() || isEditorClosed())
                        return;

                    T value = current();
                    if (value != null && !unchanged(last, value)) {
                        last = value;
                        try {
                            listener.accept(value);
                        } catch (RuntimeException exception) {
                            log.warn("Text editor observer failed", exception);
                        }
                    }
                }
            });
        }

        @Override
        public void close() {
            synchronized (fileBacking.lock()) {
                if (active.getAndSet(false)) {
                    detach.close();
                    editorSubscriptions.remove(this);
                }
            }
        }
    }

    /**
     * Returns the content-independent file backing that saves, watches and publishes this editor's document.
     *
     * @return this editor's file backing
     */
    public final EditorFileBacking<String, TextDocumentSnapshot> fileBacking() {
        return fileBacking;
    }

    @Override
    public final Path getFilePath() {
        return fileBacking.getFilePath();
    }

    /**
     * Reports whether construction successfully read the initial text from the file.
     * Missing or unreadable files use empty fallback text, which must not be published
     * as backing content. Later edits and reloads do not change this initial-load result.
     *
     * @return true if the initial file read succeeded, including an empty file
     */
    @Override
    public final boolean isInitialContentLoaded() {
        return fileBacking.isInitialContentLoaded();
    }

    /**
     * Restores the revision assigned to the editor's initially loaded, saved content.
     * Call on the JavaFX thread during initialisation, before attaching the document store.
     *
     * @param version saved backing revision assigned to the loaded content
     * @throws NullPointerException if the version is {@code null}
     */
    @Override
    public final void restoreSavedVersion(DocumentVersion version) {
        fileBacking.restoreSavedVersion(version);
    }

    /**
     * Recovers a retained draft during initialization without treating restoration as a user edit.
     * Call on the JavaFX thread before attaching the store. Stale drafts retain a pending conflict.
     *
     * @param snapshot retained editor overlay
     * @param backingVersion current backing revision, or null when backing is absent
     * @param stale whether the draft needs resolution against that baseline
     * @throws NullPointerException if the snapshot is null
     * @throws IllegalArgumentException if the overlay belongs to another document or is not text
     */
    @Override
    public final void restoreOverlay(DocumentSnapshot snapshot, DocumentVersion backingVersion, boolean stale) {
        fileBacking.restoreOverlay(snapshot, backingVersion, stale);
    }

    /**
     * Associates this editor with the store that already contains its initial backing
     * snapshot. Subsequent text changes publish immutable overlays to this store.
     * Call on the JavaFX thread after the initial backing has been published or reused.
     *
     * @param documentStore project store that owns this document's backing snapshot
     * @throws NullPointerException if the store is {@code null}
     */
    @Override
    public final void setDocumentStore(DocumentStore documentStore) {
        fileBacking.setDocumentStore(documentStore);
        documentStoreAttached();
    }

    /**
     * Notifies subclasses after the initialized document has been attached to its store.
     */
    protected void documentStoreAttached() {
    }

    /**
     * @return the associated project store, or {@code null} before initialization
     */
    protected final DocumentStore getDocumentStore() {
        return fileBacking.documentStore();
    }

    /**
     * Reports whether this editor has completed its close transition.
     *
     * @return whether this editor completed closure
     */
    @Override
    public final boolean isEditorClosed() {
        return fileBacking.isEditorClosed();
    }

    /**
     * Releases a forcibly removed editor without retrying persistence or discarding its
     * published overlay. Reopening the document can recover that draft from the store.
     */
    @Override
    public final void closeRetainingDraft() {
        synchronized (fileBacking.lock()) {
            fileBacking.closeRetainingDraft();
            close();
        }
    }

    @Override
    public void close() {
        fileBacking.close();
        if (!fileBacking.isEditorClosed() || !released.compareAndSet(false, true))
            return;

        editorSubscriptions.forEach(EditorSubscription::close);
        shutdownRegistration.close();
        Settings.TAB_WIDTH.removeListener(tabWidthListener);
        Settings.EDITOR_FONT_FAMILY.removeListener(fontFamilyListener);
        if (changeSubscription != null) {
            changeSubscription.unsubscribe();
            changeSubscription = null;
        }

        if (dirtySubscription != null) {
            dirtySubscription.unsubscribe();
            dirtySubscription = null;
        }
    }

    private void configureFontControls() {
        updateFontSizeClass();
        addEventHandler(KeyEvent.KEY_PRESSED, this::handleFontResizing);
    }

    private void updateFontSizeClass() {
        getStyleClass().removeIf(styleClass -> styleClass.startsWith("text-editor-font-size-"));
        getStyleClass().add("text-editor-font-size-" + FONT_SIZES[fontSizeIndex]);
        applyEditorStyles();
    }

    private void configureIndentationBehaviour() {
        applyEditorStyles();
        Platform.runLater(this::applyEditorStyles);
        Settings.TAB_WIDTH.addListener(tabWidthListener);
        Settings.EDITOR_FONT_FAMILY.addListener(fontFamilyListener);
        caretPositionProperty().addListener((_, _, _) -> tabIndentation = null);

        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.isControlDown() || event.isAltDown() || event.isMetaDown())
                return;

            if (!event.isConsumed() && event.getCode() == KeyCode.BACK_SPACE && !event.isShiftDown()
                && isEditable() && getSelection().getLength() == 0 && Settings.SMART_BACKSPACE.getOrDefaultValue()
                && deleteIndentationBeforeCaret()) {
                requestFollowCaret();
                event.consume();
                return;
            }

            if (event.getCode() == KeyCode.TAB) {
                event.consume();

                if (isEditable() && handleTabBeforeIndentation(event.isShiftDown()))
                    return;

                if (event.isShiftDown()) {
                    int indentWidth = Math.max(1, Settings.INDENT_WIDTH.getOrDefaultValue());
                    if (getSelection().getLength() == 0) {
                        unindentCurrentLine(indentWidth);
                    } else {
                        unindentSelected(indentWidth);
                    }
                } else {
                    if (getSelection().getLength() == 0) {
                        insertIndentAtCaret();
                    } else {
                        indentSelected();
                    }
                }
            }
        });
    }

    private boolean deleteIndentationBeforeCaret() {
        int caret = getCaretPosition();
        TabIndentation inserted = tabIndentation;
        if (inserted != null && inserted.end() == caret) {
            int end = caret - inserted.width();
            deleteText(end, caret);
            if (end > inserted.start()) {
                tabIndentation = new TabIndentation(inserted.start(), end, inserted.width());
            }

            return true;
        }

        int column = getCaretColumn();
        if (column < 2)
            return false;

        String line = getText(getCurrentParagraph());
        int tabWidth = Math.max(1, Settings.TAB_WIDTH.getOrDefaultValue());
        int visualColumn = 0;
        int trailingSpaces = 0;
        for (int index = 0; index < column; index++) {
            switch (line.charAt(index)) {
                case ' ' -> {
                    visualColumn++;
                    trailingSpaces++;
                }

                case '\t' -> {
                    visualColumn += tabWidth - visualColumn % tabWidth;
                    trailingSpaces = 0;
                }

                default -> {
                    return false;
                }
            }
        }

        int indentWidth = Math.max(1, Settings.INDENT_WIDTH.getOrDefaultValue());
        int spacesToDelete = Math.min(trailingSpaces, (visualColumn - 1) % indentWidth + 1);
        if (spacesToDelete < 2)
            return false;

        deleteText(caret - spacesToDelete, caret);
        return true;
    }

    /**
     * Lets a subclass handle Tab or Shift+Tab before it changes indentation, for example to expand a live template
     * or move between its tab stops.
     *
     * @param backwards whether Shift was held
     * @return whether Tab was handled, in which case the indentation is left unchanged
     */
    protected boolean handleTabBeforeIndentation(boolean backwards) {
        return false;
    }

    private void applyEditorStyles() {
        int tabWidth = Math.max(1, Settings.TAB_WIDTH.getOrDefaultValue());
        String fontFamily = Settings.EDITOR_FONT_FAMILY.getOrDefaultValue();
        Font font = Font.font(fontFamily, FONT_SIZES[fontSizeIndex]);
        double visualWidth = JavaFXUtils.measureTextWidth(" ".repeat(tabWidth), font);
        setStyle("-fx-font-family: \"" + fontFamily.replace("\"", "\\\"") + "\"; -fx-tab-size: " + visualWidth + "px;");
    }

    /**
     * Returns the configured whitespace for one indentation level.
     *
     * @return a tab or the configured number of spaces
     */
    protected final String indentationUnit() {
        if (Settings.INDENT_MODE.getOrDefaultValue() == IndentMode.TABS)
            return "\t";

        return " ".repeat(Math.max(1, Settings.INDENT_WIDTH.getOrDefaultValue()));
    }

    private void insertIndentAtCaret() {
        String indentString = indentationUnit();
        int caret = getCaretPosition();
        TabIndentation previous = tabIndentation;
        insertText(caret, indentString);
        int width = indentString.length();
        moveTo(caret + width);
        if (width > 1 && Settings.SMART_BACKSPACE.getOrDefaultValue()) {
            int start = previous != null && previous.end() == caret && previous.width() == width
                ? previous.start()
                : caret;
            tabIndentation = new TabIndentation(start, caret + width, width);
        }
    }

    private void unindentCurrentLine(int indentWidth) {
        int caret = getCaretPosition();
        String fullText = getText();
        int lineStart = fullText.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
        int lineEnd = fullText.indexOf('\n', caret);
        if (lineEnd == -1) {
            lineEnd = fullText.length();
        }

        String line = fullText.substring(lineStart, lineEnd);
        String modified = unindentLine(line, indentWidth);
        if (modified.equals(line))
            return;

        replaceText(lineStart, lineEnd, modified);
        moveTo(Math.max(lineStart, caret - (line.length() - modified.length())));
    }

    private void unindentSelected(int indentWidth) {
        IndexRange selection = getSelection();
        int selectionStart = selection.getStart();
        int selectionEnd = selection.getEnd();
        String fullText = getText();

        int blockStart = fullText.lastIndexOf('\n', Math.max(0, selectionStart - 1)) + 1;
        int blockEnd = fullText.indexOf('\n', selectionEnd);
        if (blockEnd == -1) {
            blockEnd = fullText.length();
        }

        String block = fullText.substring(blockStart, blockEnd);
        String[] lines = block.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            lines[i] = unindentLine(lines[i], indentWidth);
        }

        String modified = String.join("\n", lines);

        replaceText(blockStart, blockEnd, modified);
        moveTo(blockStart);
        selectRange(blockStart, blockStart + modified.length());
    }

    private String unindentLine(String line, int indentWidth) {
        if (line.startsWith("\t"))
            return line.substring(1);

        int spacesToRemove = 0;
        while (spacesToRemove < line.length()
            && spacesToRemove < indentWidth
            && line.charAt(spacesToRemove) == ' ') {
            spacesToRemove++;
        }

        return line.substring(spacesToRemove);
    }

    private void indentSelected() {
        IndexRange selection = getSelection();
        int selectionStart = selection.getStart();
        int selectionEnd = selection.getEnd();
        String fullText = getText();

        int blockStart = fullText.lastIndexOf('\n', Math.max(0, selectionStart - 1)) + 1;
        int blockEnd = fullText.indexOf('\n', selectionEnd);
        if (blockEnd == -1) {
            blockEnd = fullText.length();
        }

        String block = fullText.substring(blockStart, blockEnd);
        String indentString = indentationUnit();
        String modified = indentString + block.replace("\n", "\n" + indentString);

        replaceText(blockStart, blockEnd, modified);
        moveTo(blockStart);
        selectRange(blockStart, blockStart + modified.length());
    }

    private void subscribeToChanges() {
        dirtySubscription = plainTextChanges().subscribe(_ -> {
            tabIndentation = null;
            fileBacking.contentChanged();
        });

        changeSubscription = multiPlainChanges()
            .successionEnds(CHANGE_DEBOUNCE)
            .subscribe(changes -> {
                TextDocumentSnapshot snapshot = fileBacking.pendingSnapshot();

                List<DocumentModifiedEvent.Change> diff = changes.stream()
                    .map(change -> buildChange(snapshot.text(), change))
                    .toList();
                publishFileModifiedEvent(diff);
                fileBacking.requestAutosave(snapshot);
            });
    }

    /**
     * Immediately writes the current editor contents, bypassing the autosave delay.
     *
     * @return true when persistence succeeds, or when an already closed editor is clean
     */
    @Override
    public boolean saveNow() {
        return fileBacking.saveNow();
    }

    /**
     * Writes the current contents to a new path and makes it the backing file.
     * Attached editors reject a different path; their owner must finalize identity and store state.
     *
     * @param newPath new backing-file path
     * @return true when the save succeeds and the backing path is updated
     */
    public boolean saveAs(Path newPath) {
        return saveAs(newPath, () -> {
        });
    }

    /**
     * Writes the current contents to a new path, then lets the owner rebind its identity
     * before changing the editor's location or announcing the save. Call on the JavaFX thread.
     *
     * @param newPath destination file
     * @param rebindIdentity owner callback run after the write and before the editor switches paths
     * @return true when writing, rebinding, and updating the editor succeed
     * @see EditorFileBacking#saveAs(Path, Runnable)
     */
    public boolean saveAs(Path newPath, Runnable rebindIdentity) {
        return fileBacking.saveAs(newPath, rebindIdentity);
    }

    @Override
    public boolean saveAs(Path newPath, Consumer<? super DocumentSnapshot> finalizeSave) {
        return fileBacking.saveAs(newPath, finalizeSave);
    }

    /**
     * Prevents disposal from retrying a save after the user explicitly chose Discard.
     */
    @Override
    public void discardChangesOnClose() {
        fileBacking.discardChangesOnClose();
    }

    /**
     * Returns the current save state.
     *
     * @return current editor save state
     */
    @Override
    public EditorSaveState saveState() {
        return fileBacking.saveState();
    }

    /**
     * Exposes changes to the editor save state.
     *
     * @return read-only observable save state
     */
    @Override
    public ReadOnlyObjectProperty<EditorSaveState> saveStateProperty() {
        return fileBacking.saveStateProperty();
    }

    /**
     * Reports whether the editor is in any state other than clean.
     *
     * @return true when the save state is not CLEAN
     */
    public boolean dirty() {
        return dirty.get();
    }

    /**
     * Exposes changes to whether the editor is not clean.
     *
     * @return read-only observable dirty flag
     */
    public ReadOnlyBooleanProperty dirtyProperty() {
        return dirty.getReadOnlyProperty();
    }

    /**
     * Reports whether a save is in progress.
     *
     * @return true when the save state is SAVING
     */
    public boolean saving() {
        return saving.get();
    }

    /**
     * Exposes changes to whether a save is in progress.
     *
     * @return read-only observable saving flag
     */
    public ReadOnlyBooleanProperty savingProperty() {
        return saving.getReadOnlyProperty();
    }

    /**
     * Reports whether the editor is clean.
     *
     * @return true when the save state is CLEAN
     */
    public boolean saved() {
        return saved.get();
    }

    /**
     * Exposes changes to whether the editor is clean.
     *
     * @return read-only observable clean-state flag
     */
    public ReadOnlyBooleanProperty savedProperty() {
        return saved.getReadOnlyProperty();
    }

    /**
     * Reports whether the latest save failed.
     *
     * @return true when the save state is ERROR
     */
    public boolean saveFailed() {
        return saveFailed.get();
    }

    /**
     * Exposes changes to whether the latest save failed.
     *
     * @return read-only observable save-failure flag
     */
    public ReadOnlyBooleanProperty saveFailedProperty() {
        return saveFailed.getReadOnlyProperty();
    }

    private void publishFileModifiedEvent(List<DocumentModifiedEvent.Change> changes) {
        if (fileBacking.isBackingFileMissing())
            return;

        Path path = getFilePath();
        Railroad.EVENT_BUS.publish(new DocumentModifiedEvent(
            new FileSystemDocument(path.getFileName().toString(), path, languageId), changes));
    }

    /**
     * Rebinds this editor after its backing file has been moved or renamed. The editor
     * keeps its current in-memory content and begins saving and watching the new path.
     *
     * @param newPath new backing-file path
     */
    @Override
    public void rebind(Path newPath) {
        fileBacking.rebind(newPath);
    }

    /**
     * Marks a deleted backing file without discarding the editor's in-memory text.
     */
    @Override
    public void markBackingFileDeleted() {
        fileBacking.markBackingFileDeleted();
    }

    /**
     * Reports whether file watching or saving has detected a missing backing file.
     *
     * @return true when the backing file is marked missing
     */
    @Override
    public boolean isBackingFileMissing() {
        return fileBacking.isBackingFileMissing();
    }

    /**
     * Presents a conflict between unsaved editor text and changed disk text.
     *
     * @param disk current disk text
     */
    protected void showExternalChangeDialog(String disk) {
        if (externalChangeDialog == null) {
            externalChangeDialog = new ExternalChangeDialog(this, getFilePath(), getStyle(),
                () -> resolveExternalChange(true), () -> resolveExternalChange(false));
        }

        String mine = getText();
        externalChangeDialog.update(() -> mine, () -> disk);
    }

    /**
     * Checks whether a disk change awaits resolution against the local editor contents.
     *
     * @return true when external text is pending
     */
    @Override
    public boolean hasPendingExternalChange() {
        return fileBacking.hasPendingExternalChange();
    }

    /**
     * Resolves a presented external change by reloading the disk text or keeping and saving the editor text.
     *
     * @param reload whether to reload the disk text
     */
    protected void resolveExternalChange(boolean reload) {
        fileBacking.resolveExternalChange(reload);
    }

    private void closeExternalChangeDialog() {
        if (externalChangeDialog != null) {
            externalChangeDialog.close();
            externalChangeDialog = null;
        }
    }

    // RichTextFX stores every line terminator as '\n', so editor text never matches CRLF disk text exactly.

    private String toDiskText(String editorText) {
        String separator = lineSeparator;
        return separator.equals("\n") ? editorText : normalizeLineSeparators(editorText).replace("\n", separator);
    }

    private static boolean sameText(String first, String second) {
        return first.equals(second) || normalizeLineSeparators(first).equals(normalizeLineSeparators(second));
    }

    private static String normalizeLineSeparators(String text) {
        return text.indexOf('\r') < 0 ? text : text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String detectLineSeparator(String text) {
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '\n')
                return "\n";

            if (character == '\r')
                return index + 1 < text.length() && text.charAt(index + 1) == '\n' ? "\r\n" : "\r";
        }

        return "\n";
    }

    private final class TextBackingHost implements EditorFileBacking.Host<String, TextDocumentSnapshot> {
        @Override
        public String read(Path path) throws IOException {
            return Files.readString(path);
        }

        @Override
        public String write(Path path, String content) throws IOException {
            String diskText = toDiskText(content);
            Files.writeString(path, diskText, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            return diskText;
        }

        @Override
        public String content() {
            return getText();
        }

        @Override
        public void replaceContent(String content) {
            int caret = getCaretPosition();
            replaceText(content);
            moveTo(Math.min(caret, getLength()));
        }

        @Override
        public boolean same(String first, String second) {
            return first.equals(second);
        }

        @Override
        public boolean equivalent(String first, String second) {
            return sameText(first, second);
        }

        @Override
        public void baselineChanged(String disk) {
            lineSeparator = detectLineSeparator(disk);
        }

        @Override
        public TextDocumentSnapshot snapshot(
            DocumentId id,
            DocumentUri uri,
            DocumentVersion version,
            String languageId,
            String content
        ) {
            return new TextDocumentSnapshot(id, uri, version, languageId, DocumentOrigin.original(uri), content,
                StandardCharsets.UTF_8);
        }

        @Override
        public TextDocumentSnapshot revise(TextDocumentSnapshot snapshot, DocumentVersion version, String content) {
            return new TextDocumentSnapshot(snapshot.id(), snapshot.uri(), version, snapshot.languageId(),
                snapshot.origin(), content, snapshot.encoding());
        }

        @Override
        public TextDocumentSnapshot cast(DocumentSnapshot snapshot) {
            return snapshot instanceof TextDocumentSnapshot text ? text : null;
        }

        @Override
        public String content(TextDocumentSnapshot snapshot) {
            return snapshot.text();
        }

        @Override
        public void showExternalChange(String disk) {
            showExternalChangeDialog(disk);
        }

        @Override
        public void closeExternalChange() {
            closeExternalChangeDialog();
        }

        @Override
        public void externalChangeReadFailed() {
            if (externalChangeDialog != null) {
                externalChangeDialog.showReadError();
            }
        }

        @Override
        public void relocated() {
            JavaFXUtils.runOnApplicationThread(gutter::refresh);
        }
    }

    private static DocumentModifiedEvent.Change buildChange(String text, PlainTextChange change) {
        String inserted = change.getInserted();
        String removed = change.getRemoved();
        int position = change.getPosition();
        int netLength = change.getNetLength();

        Pair<Integer, Integer> start = getLineAndColumn(text, position);
        Pair<Integer, Integer> end = getLineAndColumn(text, position + netLength);

        return new DocumentModifiedEvent.Change(
            detectChangeType(inserted, removed),
            removed,
            inserted,
            new DocumentModifiedEvent.Range(start.getKey(), end.getKey(), start.getValue(), end.getValue()));
    }

    private static DocumentModifiedEvent.Change.Type detectChangeType(String inserted, String removed) {
        if (!inserted.isEmpty() && removed.isEmpty())
            return DocumentModifiedEvent.Change.Type.ADDED;
        else if (inserted.isEmpty() && !removed.isEmpty())
            return DocumentModifiedEvent.Change.Type.REMOVED;
        else
            return DocumentModifiedEvent.Change.Type.MODIFIED;
    }

    private static Pair<Integer, Integer> getLineAndColumn(String text, int position) {
        int line = 0;
        int column = 0;
        int limit = Math.min(position, text.length());

        for (int i = 0; i < limit; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                line++;
                column = 0;
            } else {
                column++;
            }
        }

        return new Pair<>(line, column);
    }

    private void handleFontResizing(KeyEvent event) {
        if (!event.isControlDown())
            return;

        KeyCode code = event.getCode();
        if (code != KeyCode.EQUALS && code != KeyCode.MINUS)
            return;

        int newIndex = fontSizeIndex + (code == KeyCode.EQUALS ? 1 : -1);
        if (newIndex < 0 || newIndex >= FONT_SIZES.length)
            return;

        fontSizeIndex = newIndex;
        updateFontSizeClass();
        event.consume();
    }

    private record TabIndentation(int start, int end, int width) {
    }
}
