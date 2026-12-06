package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParseException;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import dev.railroadide.railroad.ui.localized.LocalizedMenuItem;
import dev.railroadide.railroad.utility.javafx.JavaFXUtils;
import javafx.application.Platform;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.text.TextAlignment;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Shows an NBT document as a lazily built tree and switches to a message when the file is empty or not valid NBT.
 * Each tag lists at most 100 children at a time, followed by a row that shows the next 100. Reloads keep the
 * expanded and selected tags, also when the content was invalid in between.
 */
public class NbtViewerPane extends BorderPane implements NbtContentHost.Listener {
    private static final int PAGE_SIZE = 100;
    private static final KeyCombination COPY = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);

    private final TreeView<NbtNode> treeView = new TreeView<>();
    private Runnable reloadAction = () -> {
    };

    /**
     * Creates an empty viewer. Content arrives through the {@link NbtContentHost.Listener} methods.
     */
    public NbtViewerPane() {
        getStyleClass().add("nbt-viewer");
        treeView.getStyleClass().addAll("rr-tree-view", "nbt-viewer-tree");
        treeView.setCellFactory(_ -> new NbtTreeCell());
        treeView.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if ((event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)
                && treeView.getSelectionModel().getSelectedItem() instanceof ShowMoreItem more) {
                showMore(treeView, more);
                event.consume();
            } else if (COPY.match(event) && canCopySelected()) {
                copySelected(false);
                event.consume();
            }
        });

        treeView.setContextMenu(createContextMenu());

        showMessage(new LocalizedLabel("railroad.nbt.viewer.empty"));
    }

    /**
     * Copies the selected tag to the clipboard as SNBT. The show-more row and an empty selection copy nothing.
     *
     * @param prettyPrint whether to spread compounds and lists over indented lines
     */
    public void copySelected(boolean prettyPrint) {
        NbtTag tag = selectedTag();
        if (tag == null)
            return;

        var snbt = new StringBuilder();
        tag.writeSnbt(snbt, 0, prettyPrint);
        ClipboardContent content = new ClipboardContent();
        content.putString(snbt.toString());
        Clipboard.getSystemClipboard().setContent(content);
    }

    /**
     * Returns whether {@link #copySelected(boolean)} has a tag to copy.
     *
     * @return true when the tree is shown and a tag is selected
     */
    public boolean canCopySelected() {
        return selectedTag() != null;
    }

    private ContextMenu createContextMenu() {
        var copy = new LocalizedMenuItem("railroad.nbt.viewer.copy_snbt");
        copy.setOnAction(_ -> copySelected(false));
        var copyFormatted = new LocalizedMenuItem("railroad.nbt.viewer.copy_snbt_formatted");
        copyFormatted.setOnAction(_ -> copySelected(true));

        var menu = new ContextMenu(copy, copyFormatted);
        menu.setOnShowing(_ -> {
            boolean nothingSelected = !canCopySelected();
            copy.setDisable(nothingSelected);
            copyFormatted.setDisable(nothingSelected);
        });

        return menu;
    }

    private @Nullable NbtTag selectedTag() {
        if (getCenter() != treeView)
            return null;

        TreeItem<NbtNode> selected = treeView.getSelectionModel().getSelectedItem();
        return selected == null || selected instanceof ShowMoreItem ? null : selected.getValue().tag();
    }

    /**
     * Sets the action that discards in-memory content in favour of changed disk content. A viewer has no edits of
     * its own, so a conflicting external change is always resolved by reloading.
     *
     * @param reloadAction reloads the document from disk
     */
    public void setReloadAction(Runnable reloadAction) {
        this.reloadAction = Objects.requireNonNull(reloadAction, "reloadAction");
    }

    /**
     * Returns the tree that displays parsed content.
     *
     * @return content tree, populated once valid content arrives
     */
    public TreeView<NbtNode> treeView() {
        return treeView;
    }

    @Override
    public void contentParsed(NbtTag root) {
        JavaFXUtils.runOnApplicationThread(() -> showTree(root));
    }

    @Override
    public void contentInvalid(NbtParseException error) {
        String key = error instanceof SnbtParseException
            ? "railroad.nbt.viewer.invalid_snbt"
            : "railroad.nbt.viewer.invalid";
        JavaFXUtils.runOnApplicationThread(() -> showMessage(new LocalizedLabel(key, describe(error))));
    }

    @Override
    public void contentEmpty() {
        JavaFXUtils.runOnApplicationThread(() -> showMessage(new LocalizedLabel("railroad.nbt.viewer.empty")));
    }

    @Override
    public void externalChangeShown(byte[] disk) {
        Platform.runLater(reloadAction);
    }

    @Override
    public void externalChangeClosed() {
    }

    private void showTree(NbtTag root) {
        TreeItem<NbtNode> previousRoot = treeView.getRoot();
        Map<List<String>, Integer> expanded = new HashMap<>();
        List<String> selected = null;
        if (previousRoot != null) {
            collectExpanded(previousRoot, List.of(previousRoot.getValue().label()), expanded);
            selected = path(treeView.getSelectionModel().getSelectedItem());
        }

        var item = new NbtTreeItem(rootNode(root));
        treeView.setRoot(item);
        if (previousRoot == null || !previousRoot.getValue().label().equals(item.getValue().label())) {
            item.setExpanded(true);
        } else {
            restoreExpanded(item, List.of(item.getValue().label()), expanded);
        }

        TreeItem<NbtNode> selection = selected == null ? null : find(item, selected);
        if (selection != null) {
            treeView.getSelectionModel().select(selection);
        }

        setCenter(treeView);
    }

    private void showMessage(Label message) {
        message.getStyleClass().add("nbt-viewer-message");
        message.setWrapText(true);
        message.setTextAlignment(TextAlignment.CENTER);
        message.setMaxWidth(Double.MAX_VALUE);
        message.setAlignment(Pos.CENTER);
        setCenter(message);
    }

    private static NbtNode rootNode(NbtTag root) {
        Map<String, NbtTag> children = root.children();
        if (children.size() == 1) {
            Map.Entry<String, NbtTag> entry = children.entrySet().iterator().next();
            String name = entry.getKey().isEmpty() ? L18n.localize("railroad.nbt.viewer.root") : entry.getKey();
            return new NbtNode(name, entry.getValue());
        }

        return new NbtNode(L18n.localize("railroad.nbt.viewer.root"), root);
    }

    private static void collectExpanded(
        TreeItem<NbtNode> item,
        List<String> path,
        Map<List<String>, Integer> expanded
    ) {
        if (!item.isExpanded())
            return;

        expanded.put(path, item instanceof NbtTreeItem nbtItem ? nbtItem.shown : 0);
        if (item instanceof NbtTreeItem nbtItem && !nbtItem.built)
            return;

        for (TreeItem<NbtNode> child : item.getChildren()) {
            collectExpanded(child, append(path, child.getValue().label()), expanded);
        }
    }

    private static void restoreExpanded(
        TreeItem<NbtNode> item,
        List<String> path,
        Map<List<String>, Integer> expanded
    ) {
        Integer shown = expanded.get(path);
        if (shown == null)
            return;

        item.setExpanded(true);
        if (item instanceof NbtTreeItem nbtItem) {
            nbtItem.showAtLeast(Math.ceilDiv(Math.max(shown, 1), PAGE_SIZE) * PAGE_SIZE);
        }

        for (TreeItem<NbtNode> child : item.getChildren()) {
            restoreExpanded(child, append(path, child.getValue().label()), expanded);
        }
    }

    private static @Nullable List<String> path(@Nullable TreeItem<NbtNode> item) {
        if (item == null)
            return null;

        List<String> path = new ArrayList<>();
        for (TreeItem<NbtNode> current = item; current != null; current = current.getParent()) {
            path.addFirst(current.getValue().label());
        }

        return path;
    }

    private static @Nullable TreeItem<NbtNode> find(TreeItem<NbtNode> root, List<String> path) {
        if (!root.getValue().label().equals(path.getFirst()))
            return null;

        TreeItem<NbtNode> current = root;
        for (String label : path.subList(1, path.size())) {
            if (!current.isExpanded())
                return null;

            current = current.getChildren().stream().filter(child -> child.getValue().label().equals(label))
                .findFirst().orElse(null);
            if (current == null)
                return null;
        }

        return current;
    }

    private static List<String> append(List<String> path, String label) {
        List<String> appended = new ArrayList<>(path);
        appended.add(label);
        return appended;
    }

    private static void showMore(TreeView<NbtNode> tree, ShowMoreItem more) {
        TreeItem<NbtNode> first = more.owner.showMore();
        if (first != null) {
            tree.getSelectionModel().select(first);
        }
    }

    private static String describe(Throwable error) {
        Throwable cause = error;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }

        String message = cause.getMessage();
        String detail = message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
        return cause == error ? detail : error.getMessage() + ": " + detail;
    }

    /**
     * A row of the tree: a tag with the label its parent gives it in {@link NbtTag#children()}.
     *
     * @param label displayed name, unique among its siblings
     * @param tag displayed tag
     */
    public record NbtNode(String label, NbtTag tag) {
        @Override
        public @NonNull String toString() {
            return label;
        }
    }

    private static final class NbtTreeItem extends TreeItem<NbtNode> {
        private @Nullable List<Map.Entry<String, NbtTag>> childTags;
        private int shown;
        private boolean built;

        private NbtTreeItem(NbtNode node) {
            super(node);
        }

        @Override
        public boolean isLeaf() {
            return childTags().isEmpty();
        }

        @Override
        public ObservableList<TreeItem<NbtNode>> getChildren() {
            if (!built) {
                showAtLeast(PAGE_SIZE);
            }

            return super.getChildren();
        }

        private @Nullable TreeItem<NbtNode> showMore() {
            int first = shown;
            showAtLeast(shown + PAGE_SIZE);
            return first < shown ? super.getChildren().get(first) : null;
        }

        @SuppressWarnings("MathClampMigration")
        private void showAtLeast(int count) {
            built = true;
            List<Map.Entry<String, NbtTag>> entries = childTags();
            int end = Math.min(Math.max(count, shown), entries.size());
            ObservableList<TreeItem<NbtNode>> children = super.getChildren();
            if (end == shown && (shown == entries.size() || !children.isEmpty()))
                return;

            if (!children.isEmpty() && children.getLast() instanceof ShowMoreItem) {
                children.removeLast();
            }

            List<TreeItem<NbtNode>> added = new ArrayList<>();
            for (Map.Entry<String, NbtTag> entry : entries.subList(shown, end)) {
                added.add(new NbtTreeItem(new NbtNode(entry.getKey(), entry.getValue())));
            }

            if (end < entries.size()) {
                added.add(new ShowMoreItem(this, entries.size() - end));
            }

            shown = end;
            children.addAll(added);
        }

        private List<Map.Entry<String, NbtTag>> childTags() {
            if (childTags == null) {
                childTags = List.copyOf(getValue().tag().children().entrySet());
            }

            return childTags;
        }
    }

    private static final class ShowMoreItem extends TreeItem<NbtNode> {
        private final NbtTreeItem owner;
        private final int remaining;

        private ShowMoreItem(NbtTreeItem owner, int remaining) {
            super(new NbtNode("[...]", owner.getValue().tag()));
            this.owner = owner;
            this.remaining = remaining;
        }
    }

    private static final class NbtTreeCell extends TreeCell<NbtNode> {
        private final ImageView icon = new ImageView();
        private final Label name = new Label();
        private static final PseudoClass UNNAMED = PseudoClass.getPseudoClass("unnamed");
        private static final PseudoClass SHOW_MORE = PseudoClass.getPseudoClass("show-more");

        private final Label remaining = new Label();
        private final HBox row = new HBox(5);

        private NbtTreeCell() {
            icon.setSmooth(false);
            icon.setFitWidth(16);
            icon.setFitHeight(16);
            name.getStyleClass().add("nbt-name");
            row.getStyleClass().add("nbt-row");
            row.setAlignment(Pos.CENTER_LEFT);
            remaining.getStyleClass().add("nbt-remaining");
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && getTreeItem() instanceof ShowMoreItem more) {
                    showMore(getTreeView(), more);
                }
            });
        }

        @Override
        protected void updateItem(NbtNode item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            if (empty || item == null) {
                setGraphic(null);
                return;
            }

            row.pseudoClassStateChanged(SHOW_MORE, getTreeItem() instanceof ShowMoreItem);
            if (getTreeItem() instanceof ShowMoreItem more) {
                icon.setImage(null);
                name.setText(item.label());
                name.pseudoClassStateChanged(UNNAMED, false);
                remaining.setText(L18n.localize("railroad.nbt.viewer.more", more.remaining));
                row.getChildren().setAll(icon, name, remaining);
                setGraphic(row);
                return;
            }

            icon.setImage(item.tag().icon());
            boolean unnamed = item.label().isEmpty();
            name.setText(unnamed ? "\"\":" : item.label() + ":");
            name.pseudoClassStateChanged(UNNAMED, unnamed);
            row.getChildren().setAll(icon, name);
            Node value = item.tag().render();
            if (value != null) {
                row.getChildren().add(value);
            }

            setGraphic(row);
        }
    }
}
