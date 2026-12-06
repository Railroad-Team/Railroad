package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.minecraft.nbt.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.ui.RRToggleButton;
import dev.railroadide.railroad.ui.styling.ButtonSize;
import dev.railroadide.railroad.ui.styling.ButtonVariant;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.jspecify.annotations.Nullable;
import org.kordamp.ikonli.fontawesome6.FontAwesomeSolid;
import org.reactfx.Subscription;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * Shows an SNBT text editor with a toggle that opens the parsed tree beside it. The tree follows the editor's text,
 * including unsaved edits. The text always stays visible, so search and navigation never land in a hidden editor.
 */
public class SnbtEditorPane extends BorderPane {
    private static final Duration TREE_REFRESH_DELAY = Duration.ofMillis(250);

    private final TextEditorPane editor;
    private final NbtViewerPane viewer = new NbtViewerPane();
    private final SplitPane splitPane;
    private final RRToggleButton treeToggle = new RRToggleButton("railroad.snbt.editor.tree_view",
        FontAwesomeSolid.SITEMAP);
    private double dividerPosition = 0.5;
    private int latestRefresh;
    private @Nullable Subscription textSubscription;

    /**
     * Creates a pane with the tree closed. The caller keeps ownership of the editor and closes it.
     *
     * @param editor source editor of the SNBT document
     */
    public SnbtEditorPane(TextEditorPane editor) {
        this.editor = Objects.requireNonNull(editor, "editor");
        getStyleClass().add("snbt-editor");
        viewer.setCenter(null);

        treeToggle.setVariant(ButtonVariant.GHOST);
        treeToggle.setButtonSize(ButtonSize.SMALL);
        treeToggle.selectedProperty().addListener((_, _, selected) -> {
            if (selected) {
                openTree();
            } else {
                closeTree();
            }
        });

        var toolbar = new HBox(treeToggle);
        toolbar.getStyleClass().add("snbt-editor-toolbar");
        setTop(toolbar);

        splitPane = new SplitPane(new VirtualizedScrollPane<>(editor));
        splitPane.getStyleClass().add("snbt-editor-split");
        setCenter(splitPane);
    }

    /**
     * Returns whether the parsed tree is open beside the text.
     *
     * @return property that opens and closes the tree
     */
    public BooleanProperty treeVisibleProperty() {
        return treeToggle.selectedProperty();
    }

    /**
     * Returns the viewer that displays the parsed text.
     *
     * @return tree viewer, updated only while it is open
     */
    public NbtViewerPane viewer() {
        return viewer;
    }

    /**
     * Stops following the editor's text.
     */
    public void close() {
        treeToggle.setSelected(false);
    }

    @Override
    public void requestFocus() {
        editor.requestFocus();
    }

    private void openTree() {
        textSubscription = editor.multiPlainChanges().successionEnds(TREE_REFRESH_DELAY)
            .subscribe(_ -> refreshTree());
        refreshTree();
        splitPane.getItems().add(viewer);
        splitPane.setDividerPositions(dividerPosition);
    }

    private void closeTree() {
        textSubscription.unsubscribe();
        textSubscription = null;
        latestRefresh++;
        dividerPosition = splitPane.getDividerPositions()[0];
        splitPane.getItems().remove(viewer);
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
            NbtTag root = new NbtTag.CompoundTag(Map.of("", SnbtParser.parse(text)));
            return () -> viewer.contentParsed(root);
        } catch (NbtParseException exception) {
            return () -> viewer.contentInvalid(exception);
        }
    }
}
