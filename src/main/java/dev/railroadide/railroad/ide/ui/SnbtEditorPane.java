package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.ui.RRToggleButton;
import dev.railroadide.railroad.ui.localized.LocalizedTooltip;
import dev.railroadide.railroad.ui.styling.ButtonSize;
import dev.railroadide.railroad.ui.styling.ButtonVariant;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.jspecify.annotations.Nullable;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.fontawesome6.FontAwesomeSolid;
import org.reactfx.Subscription;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Shows an SNBT document as text, as a parsed tree, or as both side by side. The tree follows the editor's text,
 * including unsaved edits. Search and navigation bring hidden text back by opening the split layout. The layout
 * chosen with the toolbar is remembered for the project.
 */
public class SnbtEditorPane extends BorderPane {
    private static final Duration TREE_REFRESH_DELAY = Duration.ofMillis(250);
    private static final String LAYOUT_LOCATION = "snbt.json";

    private final Project project;
    private final TextEditorPane editor;
    private final VirtualizedScrollPane<TextEditorPane> source;
    private final NbtViewerPane viewer = new NbtViewerPane();
    private final SplitPane splitPane = new SplitPane();
    private final Map<LayoutType, RRToggleButton> layoutButtons = new EnumMap<>(LayoutType.class);
    private LayoutType layout;
    private double dividerPosition = 0.5;
    private int latestRefresh;
    private @Nullable Subscription textSubscription;

    /**
     * Creates a pane in the project's remembered layout. The caller keeps ownership of the editor and closes it.
     *
     * @param project project that remembers the layout
     * @param editor source editor of the SNBT document
     */
    public SnbtEditorPane(Project project, TextEditorPane editor) {
        this.project = Objects.requireNonNull(project, "project");
        this.editor = Objects.requireNonNull(editor, "editor");
        source = new VirtualizedScrollPane<>(editor);
        getStyleClass().add("snbt-editor");

        var group = new ToggleGroup();
        var toolbar = new HBox(new HBox(
            createLayoutButton(LayoutType.TEXT, FontAwesomeSolid.CODE, "railroad.snbt.editor.layout.text", group),
            createLayoutButton(LayoutType.SPLIT, FontAwesomeSolid.COLUMNS, "railroad.snbt.editor.layout.split", group),
            createLayoutButton(LayoutType.TREE, FontAwesomeSolid.SITEMAP, "railroad.snbt.editor.layout.tree", group)));
        toolbar.getStyleClass().add("editor-toolbar");
        setTop(toolbar);

        splitPane.getStyleClass().add("snbt-editor-split");
        setCenter(splitPane);

        editor.setRevealAction(() -> {
            if (layout == LayoutType.TREE) {
                showLayout(LayoutType.SPLIT);
            }
        });

        showLayout(project.getDataStore().readJson(LAYOUT_LOCATION, SnbtLayout.class).map(SnbtLayout::layoutType)
            .orElse(LayoutType.TEXT));
    }

    /**
     * Returns the layout currently shown.
     *
     * @return current layout
     */
    public LayoutType layoutType() {
        return layout;
    }

    /**
     * Shows a layout and remembers it for SNBT files opened later in the project.
     *
     * @param layoutType requested layout
     */
    public void applyLayout(LayoutType layoutType) {
        showLayout(layoutType);
        project.getDataStore().writeJson(LAYOUT_LOCATION, new SnbtLayout(layoutType));
    }

    /**
     * Returns the viewer that displays the parsed text.
     *
     * @return tree viewer, updated only while it is shown
     */
    public NbtViewerPane viewer() {
        return viewer;
    }

    /**
     * Stops following the editor's text.
     */
    public void close() {
        editor.setRevealAction(null);
        stopFollowingText();
    }

    @Override
    public void requestFocus() {
        applyCss();
        (layout == LayoutType.TREE ? viewer.treeView() : editor).requestFocus();
    }

    private RRToggleButton createLayoutButton(LayoutType type, Ikon icon, String tooltipKey, ToggleGroup group) {
        var button = new RRToggleButton("", icon);
        button.setSquare(true);
        button.setVariant(ButtonVariant.GHOST);
        button.setButtonSize(ButtonSize.SMALL);
        button.setTooltip(new LocalizedTooltip(tooltipKey));
        button.getStyleClass().add("icon-button");
        button.setToggleGroup(group);
        button.setOnAction(_ -> applyLayout(type));
        layoutButtons.put(type, button);
        return button;
    }

    private void showLayout(LayoutType layoutType) {
        layoutButtons.get(layoutType).setSelected(true);
        if (layoutType == layout)
            return;

        if (layout == LayoutType.SPLIT) {
            dividerPosition = splitPane.getDividerPositions()[0];
        }

        layout = layoutType;
        ObservableList<Node> items = splitPane.getItems();
        if (layoutType == LayoutType.TREE) {
            items.remove(source);
        } else if (!items.contains(source)) {
            items.addFirst(source);
        }

        if (layoutType == LayoutType.TEXT) {
            items.remove(viewer);
            stopFollowingText();
        } else if (!items.contains(viewer)) {
            items.add(viewer);
            followText();
        }

        if (layoutType == LayoutType.SPLIT) {
            splitPane.setDividerPositions(dividerPosition);
        }
    }

    private void followText() {
        textSubscription = editor.multiPlainChanges().successionEnds(TREE_REFRESH_DELAY)
            .subscribe(_ -> refreshTree());
        refreshTree();
    }

    private void stopFollowingText() {
        latestRefresh++;
        if (textSubscription != null) {
            textSubscription.unsubscribe();
            textSubscription = null;
        }
    }

    private void refreshTree() {
        String text = editor.getText();
        int refresh = ++latestRefresh;
        Thread.ofVirtual().name("railroad-snbt-tree").start(() -> {
            Runnable update = parse(text);
            Platform.runLater(() -> {
                if (refresh == latestRefresh) {
                    update.run();
                }
            });
        });
    }

    private Runnable parse(String text) {
        if (text.isBlank())
            return viewer::contentEmpty;

        try {
            NbtTag root = new CompoundTag(Map.of("", SnbtParser.parse(text)));
            return () -> viewer.contentParsed(root);
        } catch (NbtParseException exception) {
            return () -> viewer.contentInvalid(exception);
        }
    }

    /**
     * Stores the selected SNBT editor layout.
     *
     * @param layoutType text, split, or tree layout to display
     */
    public record SnbtLayout(LayoutType layoutType) {
    }

    /**
     * Selects which of the SNBT text and tree are visible.
     */
    public enum LayoutType {
        /**
         * Display only the text editor.
         */
        TEXT,
        /**
         * Display the text and the parsed tree side by side.
         */
        SPLIT,
        /**
         * Display only the parsed tree.
         */
        TREE
    }
}
