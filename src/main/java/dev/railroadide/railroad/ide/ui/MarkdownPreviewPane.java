package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.Services;
import dev.railroadide.railroad.command.Command;
import dev.railroadide.railroad.command.CommandButtons;
import dev.railroadide.railroad.command.CommandContext;
import dev.railroadide.railroad.command.CommandMenuItems;
import dev.railroadide.railroad.command.MarkdownCommands;
import dev.railroadide.railroad.ide.sst.document.api.*;
import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.plugin.spi.editor.*;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.data.ProjectDataStore;
import dev.railroadide.railroad.theme.ThemeManager;
import dev.railroadide.railroad.ui.RRButton;
import dev.railroadide.railroad.ui.RRTextField;
import dev.railroadide.railroad.ui.RRToggleButton;
import dev.railroadide.railroad.ui.RRVBox;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import dev.railroadide.railroad.ui.localized.LocalizedMenuItem;
import dev.railroadide.railroad.ui.localized.LocalizedTooltip;
import dev.railroadide.railroad.ui.styling.ButtonSize;
import dev.railroadide.railroad.ui.styling.ButtonVariant;
import dev.railroadide.railroad.window.WindowBuilder;
import dev.railroadide.railroad.utility.javafx.JavaFXUtils;
import io.github.raghultech.markdown.javafx.preview.MarkdownWebView;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Background;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.web.WebView;
import javafx.stage.Modality;
import javafx.stage.StageStyle;
import lombok.Getter;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome6.FontAwesomeBrands;
import org.kordamp.ikonli.fontawesome6.FontAwesomeSolid;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Displays Markdown source, rendered preview, or both with editing and layout controls.
 */
public class MarkdownPreviewPane extends RRVBox implements AutoCloseable {
    /**
     * Matches a decimal list marker followed by a word.
     */
    public static final Pattern NUMBERED_LIST_PATTERN = Pattern.compile("\\d+\\. \\w+");
    /**
     * Matches an asterisk list marker followed by text.
     */
    public static final Pattern BULLET_LIST_PATTERN = Pattern.compile("\\* .+");
    /**
     * Matches a dash list marker followed by text.
     */
    public static final Pattern DASH_LIST_PATTERN = Pattern.compile("- .+");
    private static final Pattern HTML_LIST_ITEM_PATTERN = Pattern.compile("\\s*<li>.*</li>\\s*");

    private static final MarkdownLayoutType DEFAULT_MARKDOWN_LAYOUT = MarkdownLayoutType.SPLIT;
    private static final String MARKDOWN_LAYOUT_LOCATION = "markdown.json";

    private final MarkdownWebView preview;
    private final DocumentId documentId;
    @Getter
    private Path markdownFile;
    private boolean closed;
    private final String initialContent;
    private DocumentStore documentStore;
    private DocumentStore.ChangeSubscription storeSubscription;
    private final AtomicBoolean refreshQueued = new AtomicBoolean();
    private final List<SnapshotObserver> snapshotObservers = new ArrayList<>();
    private final List<SelectionObserver> selectionObservers = new ArrayList<>();
    private final TextEditorAccess textEditorAccess = new MarkdownTextAccess();
    private EventHandler<KeyEvent> sourceKeyHandler;
    private ChangeListener<Double> sourceScrollListener;
    private VirtualizedScrollPane<TextEditorPane> sourceViewport;
    private MarkdownLayoutType currentLayout;
    private String renderedText;

    private WebView webViewPane;

    private final HBox toolbar;
    private final HBox markdownButtons;
    private final Map<MarkdownLayoutType, RRToggleButton> layoutButtons = new EnumMap<>(MarkdownLayoutType.class);
    private final Region themeColors = new Region();

    private final Project project;

    private double scrollAmount;

    private final ObjectProperty<TextEditorPane> editor = new SimpleObjectProperty<>();

    /**
     * Returns the property holding the Markdown source editor.
     * The value is {@code null} until the editor is created and is cleared
     * when this pane is closed.
     *
     * @return the non-null property holding the Markdown source editor
     */
    public ObservableValue<TextEditorPane> editorProperty() {
        return editor;
    }

    @Override
    public void close() {
        if (closed)
            return;

        TextEditorPane textEditorPane = getMarkdownEditorPane();
        if (textEditorPane != null) {
            textEditorPane.close();
            if (!textEditorPane.isEditorClosed())
                return;

            textEditorPane.removeEventFilter(KeyEvent.KEY_PRESSED, sourceKeyHandler);
            textEditorPane.estimatedScrollYProperty().removeListener(sourceScrollListener);
            if (sourceViewport != null) {
                sourceViewport.removeContent();
                sourceViewport = null;
            }

            editor.setValue(null);
        }

        closed = true;
        if (storeSubscription != null) {
            storeSubscription.close();
            storeSubscription = null;
        }

        List.copyOf(snapshotObservers).forEach(SnapshotObserver::close);
        List.copyOf(selectionObservers).forEach(SelectionObserver::close);
        if (webViewPane != null) {
            webViewPane.getEngine().load(null);
        }
    }

    /**
     * Updates the source location used when the source editor is created after a move.
     *
     * @param path current document path
     */
    public void rebind(Path path) {
        markdownFile = Objects.requireNonNull(path).toAbsolutePath().normalize();
        if (!closed && documentStore != null && getMarkdownEditorPane() == null
            && !Services.IDE_STATE.isDocumentWatched(markdownFile)) {
            codeView();
        }
    }

    /**
     * Attaches preview rendering to the authoritative document. A retained draft acquires a hidden
     * source editor so existing dirty-state, save and close ownership continue to protect it.
     * Documents outside project watcher coverage also acquire a source for its existing watcher.
     * Clean preview-only documents covered by project watching remain lazy.
     *
     * @param store initialized project document store
     */
    public void setDocumentStore(DocumentStore store) {
        requireEditorThread();
        if (closed || documentStore != null)
            throw new IllegalStateException("Markdown view is closed or already initialized");

        documentStore = Objects.requireNonNull(store);
        if (getMarkdownEditorPane() == null && initialContent != null && store.current(documentId).isEmpty()) {
            DocumentUri uri = DocumentUri.fromPath(markdownFile);
            DocumentVersion version = store.latestVersion(documentId).map(DocumentVersion::next)
                .orElse(DocumentVersion.initial());
            try {
                store.publishBacking(new TextDocumentSnapshot(documentId, uri, version, "markdown",
                    DocumentOrigin.original(uri), initialContent, StandardCharsets.UTF_8), null);
            } catch (IllegalStateException competingPublication) {
                if (store.current(documentId).isEmpty())
                    throw competingPublication;
            }
        }

        if (getMarkdownEditorPane() == null
            && (store.state(documentId).map(state -> state.overlay() != null).orElse(false)
                || !Services.IDE_STATE.isDocumentWatched(markdownFile))) {
            codeView();
        }

        storeSubscription = store.onChange(this::queuePublishedRefresh);
        refreshPublishedContent();
    }

    /**
     * Returns source operations without materializing the Markdown source editor.
     *
     * @return stable source capability for this view's lifetime
     */
    public TextEditorAccess textEditorAccess() {
        return textEditorAccess;
    }

    private static void requireEditorThread() {
        if (!Platform.isFxApplicationThread())
            throw new IllegalStateException("Text editor operations require the editor UI thread");
    }

    private TextDocumentSnapshot publishedSnapshot() {
        if (closed || documentStore == null)
            return null;

        DocumentSnapshot current = documentStore.current(documentId).orElse(null);
        if (!(current instanceof TextDocumentSnapshot snapshot)
            || !snapshot.uri().equals(DocumentUri.fromPath(markdownFile)))
            return null;

        TextEditorPane source = getMarkdownEditorPane();
        return source == null || !source.isEditorClosed() && source.getText().equals(snapshot.text()) ? snapshot : null;
    }

    private static boolean sameSnapshot(TextDocumentSnapshot first, TextDocumentSnapshot second) {
        return first != null && second != null && first.id().equals(second.id())
            && first.version().equals(second.version()) && first.uri().equals(second.uri())
            && first.languageId().equals(second.languageId()) && first.origin().equals(second.origin())
            && first.encoding().equals(second.encoding()) && first.text().equals(second.text());
    }

    private void queuePublishedRefresh() {
        if (refreshQueued.compareAndSet(false, true)) {
            Platform.runLater(() -> {
                refreshQueued.set(false);
                refreshPublishedContent();
            });
        }
    }

    private void refreshPublishedContent() {
        TextDocumentSnapshot snapshot = publishedSnapshot();
        if (snapshot == null)
            return;

        if (!snapshot.text().equals(renderedText)) {
            renderedText = snapshot.text();
            preview.setContent(renderedText);
        }

        List.copyOf(snapshotObservers).forEach(observer -> observer.deliver(snapshot));
    }

    private TextEditorAccess revealSource() {
        if (closed)
            throw new IllegalStateException("Markdown view is closed");

        if (currentLayout == MarkdownLayoutType.PREVIEW) {
            switchLayout(MarkdownLayoutType.SPLIT);
        }

        return codeView().textEditorAccess();
    }

    private final class MarkdownTextAccess implements TextEditorAccess {
        @Override
        public void reveal() {
            requireEditorThread();
            revealSource().reveal();
        }

        @Override
        public TextDocumentSnapshot snapshot() {
            requireEditorThread();
            TextDocumentSnapshot snapshot = publishedSnapshot();
            if (snapshot == null)
                throw new IllegalStateException("No reconciled published Markdown source is available");

            return snapshot;
        }

        @Override
        public TextSelection selection() {
            requireEditorThread();
            if (closed)
                throw new IllegalStateException("Markdown view is closed");

            TextEditorPane source = getMarkdownEditorPane();
            return source == null ? new TextSelection(0, 0) : source.textEditorAccess().selection();
        }

        private EditResult validateExpected(TextDocumentSnapshot expected) {
            if (closed)
                return EditResult.CLOSED;

            if (expected == null)
                return EditResult.INVALID;

            TextDocumentSnapshot current = publishedSnapshot();
            if (current == null)
                return EditResult.UNAVAILABLE;

            return sameSnapshot(expected, current) ? EditResult.APPLIED : EditResult.STALE;
        }

        @Override
        public EditResult selectAndReveal(TextDocumentSnapshot expected, TextSelection selection) {
            requireEditorThread();
            EditResult validation = validateExpected(expected);
            if (validation != EditResult.APPLIED)
                return validation;

            if (selection == null || selection.anchor() > expected.text().length()
                || selection.caret() > expected.text().length())
                return EditResult.INVALID;

            return revealSource().selectAndReveal(expected, selection);
        }

        @Override
        public boolean isEditable() {
            requireEditorThread();
            TextEditorPane source = getMarkdownEditorPane();
            return !closed && (source == null
                ? !Files.exists(markdownFile) || Files.isWritable(markdownFile)
                : source.textEditorAccess().isEditable());
        }

        @Override
        public EditResult replace(TextDocumentSnapshot expected, List<TextReplacement> replacements) {
            requireEditorThread();
            EditResult validation = validateExpected(expected);
            if (validation != EditResult.APPLIED)
                return validation;

            if (!isEditable())
                return EditResult.READ_ONLY;

            return revealSource().replace(expected, replacements);
        }

        @Override
        public EditorSubscription observe(Consumer<TextDocumentSnapshot> listener) {
            requireEditorThread();
            if (closed || documentStore == null)
                throw new IllegalStateException("Markdown view is closed or not initialized");

            var observer = new SnapshotObserver(Objects.requireNonNull(listener));
            snapshotObservers.add(observer);
            queuePublishedRefresh();
            return observer;
        }

        @Override
        public EditorSubscription observeSelection(Consumer<TextSelection> listener) {
            requireEditorThread();
            if (closed)
                throw new IllegalStateException("Markdown view is closed");

            var observer = new SelectionObserver(Objects.requireNonNull(listener));
            selectionObservers.add(observer);
            observer.bindSource();
            return observer;
        }
    }

    private final class SnapshotObserver implements EditorSubscription {
        private final Consumer<TextDocumentSnapshot> listener;
        private TextDocumentSnapshot previous;
        private volatile boolean disposed;

        private SnapshotObserver(Consumer<TextDocumentSnapshot> listener) {
            this.listener = listener;
        }

        private void deliver(TextDocumentSnapshot snapshot) {
            if (!disposed && !closed && !sameSnapshot(previous, snapshot)) {
                previous = snapshot;
                try {
                    listener.accept(snapshot);
                } catch (RuntimeException exception) {
                    Railroad.LOGGER.warn("Markdown text observer failed", exception);
                }
            }
        }

        @Override
        public void close() {
            disposed = true;
            JavaFXUtils.runOnApplicationThread(() -> snapshotObservers.remove(this));
        }
    }

    private final class SelectionObserver implements EditorSubscription {
        private final Consumer<TextSelection> listener;
        private TextSelection previous;
        private EditorSubscription sourceSubscription;
        private volatile boolean disposed;

        private SelectionObserver(Consumer<TextSelection> listener) {
            this.listener = listener;
        }

        private void bindSource() {
            if (disposed || closed)
                return;

            TextEditorPane source = getMarkdownEditorPane();
            if (source == null) {
                Platform.runLater(() -> {
                    if (!disposed && !closed) {
                        deliver(textEditorAccess.selection());
                    }
                });
            } else if (sourceSubscription == null) {
                sourceSubscription = source.textEditorAccess().observeSelection(this::deliver);
            }
        }

        private void deliver(TextSelection selection) {
            if (!disposed && !closed && !selection.equals(previous)) {
                previous = selection;
                try {
                    listener.accept(selection);
                } catch (RuntimeException exception) {
                    Railroad.LOGGER.warn("Markdown selection observer failed", exception);
                }
            }
        }

        @Override
        public void close() {
            disposed = true;
            JavaFXUtils.runOnApplicationThread(() -> {
                if (sourceSubscription != null) {
                    sourceSubscription.close();
                    sourceSubscription = null;
                }

                selectionObservers.remove(this);
            });
        }
    }

    /**
     * Loads a Markdown file and restores the project preview layout.
     *
     * @param documentId authoritative logical identity retained by the lazy source editor
     * @param markdownFile Markdown file to load and edit
     * @param project project whose files and workspace are being displayed
     */
    public MarkdownPreviewPane(DocumentId documentId, Path markdownFile, Project project) {
        this.documentId = Objects.requireNonNull(documentId, "documentId");
        this.markdownFile = markdownFile;
        this.project = project;

        String loaded = null;
        try {
            loaded = Files.readString(markdownFile);
        } catch (IOException exception) {
            Railroad.LOGGER.error("Unable to read markdown file when previewing.", exception);
        }

        initialContent = loaded;
        renderedText = loaded == null ? "" : loaded;
        preview = new MarkdownWebView(renderedText, Railroad.getHostServicess());

        getStyleClass().add("markdown-editor");
        markdownButtons = createMarkdownButtons();
        HBox.setHgrow(markdownButtons, Priority.ALWAYS);
        toolbar = new HBox(markdownButtons, createViewButtons());
        toolbar.getStyleClass().add("editor-toolbar");
        toolbar.setMinHeight(Region.USE_PREF_SIZE);

        themeColors.getStyleClass().add("markdown-theme-colors");
        themeColors.setManaged(false);
        themeColors.backgroundProperty().addListener((_, _, background) -> applyThemeColors(background));
        preview.setDarkMode(ThemeManager.getTheme().contains("dark"));

        ProjectDataStore dataStore = project.getDataStore();

        Optional<MarkdownLayout> markdownLayout = dataStore.readJson(MARKDOWN_LAYOUT_LOCATION, MarkdownLayout.class);

        MarkdownLayout layout = markdownLayout.orElseGet(() -> new MarkdownLayout(DEFAULT_MARKDOWN_LAYOUT));
        switchLayout(layout.layoutType());
    }

    /**
     * Returns the markdown editor pane property
     *
     * @return markdown editor pane (TextEditorPane)
     */
    public TextEditorPane getMarkdownEditorPane() {
        return editor.get();
    }

    private TextEditorPane codeView() {
        if (closed)
            throw new IllegalStateException("Markdown view is closed");

        TextEditorPane textEditorPane = getMarkdownEditorPane();
        if (textEditorPane != null) {
            restoreEditorScroll();
            return textEditorPane;
        }

        editor.setValue(new TextEditorPane(documentId, markdownFile, "markdown"));

        TextEditorPane newTextEditorPane = getMarkdownEditorPane();

        sourceKeyHandler = event -> {
            if (event.getCode().equals(KeyCode.ENTER)) {
                int caret = newTextEditorPane.getCaretPosition();
                String upToCaret = newTextEditorPane.getText(0, caret);
                String lastLine = upToCaret.substring(upToCaret.lastIndexOf("\n") + 1);

                if (NUMBERED_LIST_PATTERN.matcher(lastLine).matches()) {
                    event.consume();

                    int previousLineNumber = Integer.parseInt(lastLine.split("\\.")[0]);
                    newTextEditorPane.insertText(caret, "\n" + (previousLineNumber + 1) + ". ");
                }

                if (BULLET_LIST_PATTERN.matcher(lastLine).matches()) {
                    event.consume();

                    newTextEditorPane.insertText(caret, "\n* ");
                }

                if (DASH_LIST_PATTERN.matcher(lastLine).matches()) {
                    event.consume();

                    newTextEditorPane.insertText(caret, "\n- ");
                }

                if (HTML_LIST_ITEM_PATTERN.matcher(lastLine).matches()) {
                    event.consume();

                    String item = "\n<li></li>";
                    newTextEditorPane.insertText(caret, item);
                    newTextEditorPane.moveTo(caret + "\n<li>".length());
                }
            }
        };

        newTextEditorPane.addEventFilter(KeyEvent.KEY_PRESSED, sourceKeyHandler);
        sourceScrollListener = (_, _, offset) -> scrollAmount = offset;
        newTextEditorPane.estimatedScrollYProperty().addListener(sourceScrollListener);
        List.copyOf(selectionObservers).forEach(SelectionObserver::bindSource);
        queuePublishedRefresh();

        restoreEditorScroll();

        return newTextEditorPane;
    }

    private SplitPane splitView() {
        var splitPane = new SplitPane(sourceView(), previewView());
        // ensure divider is applied after layout to avoid a 0 width child
        Platform.runLater(() -> {
            if (closed)
                return;

            splitPane.setDividerPosition(0, 0.5);
            restoreEditorScroll();
        });

        return splitPane;
    }

    private VirtualizedScrollPane<TextEditorPane> sourceView() {
        TextEditorPane source = codeView();
        if (sourceViewport == null) {
            sourceViewport = new VirtualizedScrollPane<>(source);
        }

        return sourceViewport;
    }

    private WebView previewView() {
        if (webViewPane != null)
            return webViewPane;

        webViewPane = preview.launch();
        return webViewPane;
    }

    private void switchLayout(MarkdownLayoutType layoutType) {
        if (closed)
            throw new IllegalStateException("Markdown view is closed");

        currentLayout = layoutType;
        layoutButtons.get(layoutType).setSelected(true);
        markdownButtons.setVisible(layoutType != MarkdownLayoutType.PREVIEW);

        getChildren().clear();
        Node pane = switch (layoutType) {
            case CODE -> sourceView();
            case PREVIEW -> previewView();
            case SPLIT -> splitView();
        };

        getChildren().addAll(toolbar, pane, themeColors);
        VBox.setVgrow(pane, Priority.ALWAYS);
    }

    private void applyThemeColors(Background background) {
        if (background == null || background.getFills().size() != 5)
            return;

        List<Color> colors = background.getFills().stream().map(fill -> (Color) fill.getFill()).toList();
        preview.getWebView().setPageFill(colors.getFirst());
        String css = """
            body { background: %1$s !important; color: %2$s !important; }
            a { color: %3$s !important; }
            h1, pre, th, td, .copy-button { border-color: %4$s !important; }
            blockquote { border-color: %3$s !important; background: %5$s !important; }
            :not(pre) > code, pre, .hljs, th, .copy-button { background: %5$s !important; }
            .copy-button { color: %2$s !important; }
            hr { background: %4$s !important; }
            """.formatted(colors.stream().map(MarkdownPreviewPane::cssColor).toArray());
        preview.getWebView().getEngine().setUserStyleSheetLocation("data:text/css;charset=utf-8;base64,"
            + Base64.getEncoder().encodeToString(css.getBytes(StandardCharsets.UTF_8)));

        boolean dark = colors.getFirst().getBrightness() < 0.5;
        if (preview.getisDarkMode() != dark) {
            preview.setDarkMode(dark);
        }
    }

    private static String cssColor(Color color) {
        return "rgba(%d, %d, %d, %s)".formatted(Math.round(color.getRed() * 255),
            Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255), color.getOpacity());
    }

    private void restoreEditorScroll() {
        TextEditorPane textEditorPane = getMarkdownEditorPane();
        if (textEditorPane != null) {
            double offset = scrollAmount;
            Platform.runLater(() -> {
                if (!closed && !textEditorPane.isEditorClosed()) {
                    textEditorPane.scrollToPixel(0, offset);
                }
            });
        }
    }

    private HBox createViewButtons() {
        var group = new ToggleGroup();
        return new HBox(
            createLayoutButton(MarkdownLayoutType.CODE, MarkdownCommands.CODE, FontAwesomeSolid.CODE, "code", group),
            createLayoutButton(MarkdownLayoutType.SPLIT, MarkdownCommands.SPLIT, FontAwesomeSolid.COLUMNS, "split",
                group),
            createLayoutButton(MarkdownLayoutType.PREVIEW, MarkdownCommands.PREVIEW, FontAwesomeBrands.MARKDOWN,
                "preview", group));
    }

    private RRToggleButton createLayoutButton(
        MarkdownLayoutType type,
        Command<MarkdownPreviewPane> command,
        Ikon icon,
        String name,
        ToggleGroup group
    ) {
        var button = new RRToggleButton("", icon);
        button.setSquare(true);
        button.setVariant(ButtonVariant.GHOST);
        button.setButtonSize(ButtonSize.SMALL);
        button.setTooltip(new LocalizedTooltip("railroad.markdown.layout." + name));
        button.getStyleClass().add("icon-button");
        button.setToggleGroup(group);
        CommandButtons.bind(button, command, () -> CommandContext.withArgument(project, this, this));
        layoutButtons.put(type, button);
        return button;
    }

    private HBox createMarkdownButtons() {
        RRButton headingButton = createButton(FontAwesomeSolid.HEADING, "heading");
        var headingMenu = new ContextMenu();
        for (int level = 1; level <= 6; level++) {
            var item = new LocalizedMenuItem("railroad.markdown.toolbar.heading_" + level);
            CommandMenuItems.bind(item, MarkdownCommands.heading(level),
                () -> CommandContext.withArgument(project, this, this));
            headingMenu.getItems().add(item);
        }

        headingButton.setOnAction(_ -> {
            if (!headingMenu.isShowing()) {
                headingMenu.show(headingButton, Side.BOTTOM, 0, 0);
            } else {
                headingMenu.hide();
            }
        });

        return new HBox(
            headingButton,
            createInsertionButton(FontAwesomeSolid.BOLD, "bold", "**"),
            createInsertionButton(FontAwesomeSolid.ITALIC, "italic", "_"),
            createInsertionButton(FontAwesomeSolid.STRIKETHROUGH, "strikethrough", "~~"),
            new Separator(Orientation.VERTICAL),
            createInsertionButton(FontAwesomeSolid.LIST_UL, "unordered_list", "- "),
            createInsertionButton(FontAwesomeSolid.LIST_OL, "ordered_list", "1. "),
            createInsertionButton(FontAwesomeSolid.TASKS, "task_list", "- [ ]"),
            new Separator(Orientation.VERTICAL),
            createInsertionButton(FontAwesomeSolid.QUOTE_LEFT, "quote", "> "),
            createInsertionButton(FontAwesomeSolid.CODE, "code", "`"),
            createInsertionButton(FontAwesomeSolid.FILE_CODE, "code_block", "```"),
            createInsertionButton(FontAwesomeSolid.MINUS, "horizontal_rule", "---"),
            new Separator(Orientation.VERTICAL),
            createInsertionButton(FontAwesomeSolid.LINK, "link", "["),
            createCommandButton(FontAwesomeSolid.IMAGE, "image", MarkdownCommands.IMAGE));
    }

    private RRButton createInsertionButton(Ikon icon, String name, String prefix) {
        return createCommandButton(icon, name, MarkdownCommands.insertion(prefix));
    }

    private RRButton createCommandButton(Ikon icon, String name, Command<MarkdownPreviewPane> command) {
        RRButton button = createButton(icon, name);
        CommandButtons.bind(button, command, () -> CommandContext.withArgument(project, this, this));
        return button;
    }

    private static RRButton createButton(Ikon icon, String name) {
        var button = new RRButton("", icon);
        button.setSquare(true);
        button.setVariant(ButtonVariant.GHOST);
        button.setButtonSize(ButtonSize.SMALL);
        button.setTooltip(new LocalizedTooltip("railroad.markdown.toolbar." + name));
        button.getStyleClass().add("icon-button");
        return button;
    }

    /**
     * Applies and persists the layout selected by an existing toolbar action.
     *
     * @param layoutType requested layout
     */
    public void applyLayout(MarkdownLayoutType layoutType) {
        switchLayout(layoutType);
        project.getDataStore().writeJson(MARKDOWN_LAYOUT_LOCATION, new MarkdownLayout(layoutType));
    }

    /**
     * Inserts the syntax used by the existing Markdown formatting toolbar.
     *
     * @param prefix syntax inserted before the caret
     * @param postfix closing syntax, or null for a prefix followed by a space
     */
    public void insertMarkdown(String prefix, String postfix) {
        TextEditorPane editor = editorForInsertion();
        int caret = editor.getCaretPosition();
        editor.insertText(caret, prefix + (postfix == null ? " " : postfix));
        if (postfix != null) {
            editor.moveTo(caret + prefix.length());
        }

        editor.requestFocus();
    }

    private TextEditorPane editorForInsertion() {
        return getMarkdownEditorPane() == null ? codeView() : getMarkdownEditorPane();
    }

    /**
     * Opens the image-insertion dialog.
     */
    public void imageDialog() {
        var title = new LocalizedLabel("railroad.markdown.image_dialog.heading");
        title.getStyleClass().add("create-file-title");
        var header = new VBox(title);
        header.getStyleClass().add("create-file-header");

        var altText = new RRTextField();
        TextEditorPane currentEditor = getMarkdownEditorPane();
        if (currentEditor != null && !currentEditor.getSelectedText().isBlank()) {
            altText.setText(currentEditor.getSelectedText());
        }

        var altTextLabel = new LocalizedLabel("railroad.markdown.image_dialog.image_alt_text");
        altTextLabel.setLabelFor(altText);
        var uri = new RRTextField();
        var uriLabel = new LocalizedLabel("railroad.markdown.image_dialog.image_uri_prompt");
        uriLabel.setLabelFor(uri);

        RRButton cancel = RRButton.secondary("railroad.generic.cancel");
        cancel.setCancelButton(true);
        cancel.setOnAction(_ -> cancel.getScene().getWindow().hide());
        RRButton insert = RRButton.primary("railroad.markdown.image_dialog.insert");
        insert.setDefaultButton(true);
        insert.disableProperty().bind(Bindings.createBooleanBinding(() -> uri.getText().isBlank(),
            uri.textProperty()));
        insert.setOnAction(_ -> {
            insertMarkdownImage(altText.getText(), uri.getText());
            insert.getScene().getWindow().hide();
        });

        var footer = new HBox(8, cancel, insert);
        footer.getStyleClass().add("create-file-footer");
        footer.setAlignment(Pos.CENTER_RIGHT);

        var form = new VBox(header, new VBox(6, altTextLabel, altText), new VBox(6, uriLabel, uri), footer);
        form.getStyleClass().add("create-file-dialog");
        WindowBuilder.create()
            .title("railroad.markdown.image_dialog.heading", true)
            .stageStyle(StageStyle.UTILITY)
            .owner(getScene().getWindow())
            .modality(Modality.WINDOW_MODAL)
            .resizable(false)
            .scene(new Scene(form))
            .build();
        (altText.getText().isBlank() ? altText : uri).requestFocus();
    }

    private void insertMarkdownImage(String altText, String uri) {
        if (uri == null || uri.trim().isEmpty())
            return;

        uri = uri.trim()
            .replace("\\", "\\\\")
            .replace(")", "\\)");

        altText = altText.trim()
            .replace("\\", "\\\\")
            .replace("[", "\\[")
            .replace("]", "\\]");

        TextEditorPane editor = editorForInsertion();
        String markdown = "![" + altText + "](" + uri + ")";
        IndexRange selection = editor.getSelection();
        editor.replaceText(selection.getStart(), selection.getEnd(), markdown);
        editor.requestFocus();
    }

    /**
     * Stores the selected Markdown editor layout.
     *
     * @param layoutType source, preview, or split layout to display
     */
    public record MarkdownLayout(MarkdownLayoutType layoutType) {
    }

    /**
     * Selects which Markdown source and preview panes are visible.
     */
    public enum MarkdownLayoutType {
        /**
         * Display source and rendered Markdown side by side.
         */
        SPLIT,
        /**
         * Display only the rendered Markdown preview.
         */
        PREVIEW,
        /**
         * Display only the Markdown source editor.
         */
        CODE
    }
}
