package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtSyntax;
import javafx.scene.input.DataFormat;
import dev.railroadide.railroad.ide.ui.codeeditor.ExternalChangeDialog;
import dev.railroadide.railroad.minecraft.nbt.NbtDocument;
import dev.railroadide.railroad.minecraft.nbt.NbtEditException;
import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.NbtPath;
import dev.railroadide.railroad.minecraft.nbt.NbtValueEditor;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtContainer;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;
import dev.railroadide.railroad.ui.localized.LocalizedMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.stage.WindowEvent;
import java.util.function.BooleanSupplier;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParseException;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import dev.railroadide.railroad.ui.localized.LocalizedMenuItem;
import dev.railroadide.railroad.utility.javafx.JavaFXUtils;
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
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Shows an NBT document as a lazily built tree and switches to a message when the file is empty or not valid NBT.
 * Each tag lists at most 100 children at a time, followed by a row that shows the next 100. Reloads keep the
 * expanded and selected tags, also when the content was invalid in between. The tree is read-only until it is given a
 * {@link #setHost(NbtContentHost) host} to edit.
 */
public class NbtViewerPane extends BorderPane implements NbtContentHost.Listener {
    private static final int PAGE_SIZE = 100;
    private static final DataFormat NAME_FORMAT = format("application/x-railroad-nbt-name");
    private static final DataFormat TAG_FORMAT = format("application/x-railroad-nbt-tag");
    private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F]");
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private static final KeyCombination COPY = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);

    private final TreeView<NbtNode> treeView = new TreeView<>();
    private final ContextMenu contextMenu = createContextMenu();
    private Supplier<@Nullable String> targetVersion = () -> null;
    private @Nullable NbtContentHost host;
    private @Nullable NbtDocument document;
    private @Nullable Editing editing;
    private @Nullable RowError rowError;
    private @Nullable ExternalChangeDialog externalChangeDialog;
    private NbtAnnotator annotator = (_, _) -> null;

    /**
     * Creates a blank viewer. Content arrives through the {@link NbtContentHost.Listener} methods.
     */
    public NbtViewerPane() {
        getStyleClass().add("nbt-viewer");
        treeView.getStyleClass().addAll("rr-tree-view", "nbt-viewer-tree");
        treeView.setCellFactory(_ -> new NbtTreeCell());
        treeView.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (editing != null)
                return;

            TreeItem<NbtNode> selected = selectedItem();
            if ((event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)
                && treeView.getSelectionModel().getSelectedItem() instanceof ShowMoreItem more) {
                showMore(treeView, more);
                event.consume();
            } else if (COPY.match(event) && canCopySelected()) {
                copySelected(false);
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER && canEditValue(selected)) {
                editValue(selected);
                event.consume();
            } else if (event.getCode() == KeyCode.F2 && canRename(selected)) {
                editName(selected);
                event.consume();
            } else if (event.getCode() == KeyCode.F2 && canEditValue(selected)) {
                editValue(selected);
                event.consume();
            } else if (event.getCode() == KeyCode.DELETE && canDelete(selected)) {
                delete(selected);
                event.consume();
            }
        });

        treeView.getSelectionModel().selectedItemProperty().addListener(_ -> showError(null));
        treeView.setContextMenu(contextMenu);
    }

    /**
     * Makes the viewer copy SNBT that a version of Minecraft can read, and refuse to paste lists that it cannot store.
     *
     * @param targetVersion returns the ID of the version the document is written for, or null if it is unknown
     */
    public void setTargetVersion(Supplier<@Nullable String> targetVersion) {
        this.targetVersion = Objects.requireNonNull(targetVersion, "targetVersion");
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

        ClipboardContent content = new ClipboardContent();
        content.putString(toSnbt(tag, new SnbtFormat(prettyPrint, targetVersion.get())));
        content.put(TAG_FORMAT, toExactSnbt(tag));
        TreeItem<NbtNode> selected = selectedItem();
        if (canRename(selected)) {
            content.put(NAME_FORMAT, name(documentPath(selected)));
        }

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

    /**
     * Returns whether {@link #cutSelected()} has a tag to cut.
     *
     * @return true when a tag other than the root is selected and the document is editable
     */
    public boolean canCutSelected() {
        return canDelete(selectedItem());
    }

    /**
     * Copies the selected tag to the clipboard as SNBT and removes it from the document.
     */
    public void cutSelected() {
        if (canCutSelected()) {
            copySelected(false);
            delete(selectedItem());
        }
    }

    /**
     * Returns whether {@link #paste()} has text to paste and a place to paste it.
     *
     * @return true when a tag of an editable document is selected and the clipboard contains text
     */
    public boolean canPaste() {
        return isEditable(selectedItem()) && Clipboard.getSystemClipboard().hasString();
    }

    /**
     * Adds the SNBT on the clipboard to the selected tag, or after it if the selected tag cannot contain it. A tag
     * copied
     * from a viewer keeps its name where it is unused; other tags can be named in place. Failures are shown beside the
     * selected tag.
     */
    public void paste() {
        if (!canPaste())
            return;

        Clipboard clipboard = Clipboard.getSystemClipboard();
        String snbt = clipboard.getContent(TAG_FORMAT) instanceof String exact ? exact : clipboard.getString();
        List<SnbtSyntax.Use> mixedLists = new ArrayList<>();
        NbtTag tag;
        try {
            tag = SnbtParser.parse(snbt, use -> {
                if (use.syntax() == SnbtSyntax.MIXED_LIST) {
                    mixedLists.add(use);
                }
            });
        } catch (NbtParseException exception) {
            showError(L18n.localize("railroad.nbt.edit.cannot_paste", describe(exception)));
            return;
        }

        String version = targetVersion.get();
        if (!mixedLists.isEmpty() && version != null && !SnbtSyntax.MIXED_LIST.isReadableBy(version)) {
            showError(mixedLists.getFirst().describeProblem(version));
            return;
        }

        TreeItem<NbtNode> selected = selectedItem();
        NbtTagTypeDefinition<?> type = NbtTagTypeRegistry.findByTag(tag);
        String name = clipboard.getContent(NAME_FORMAT) instanceof String copiedName ? copiedName : null;
        if (selected.getValue().tag() instanceof NbtContainer container
            && (container.accepts(type) || selected.getParent() == null)) {
            insert(documentPath(selected), container.size(), name, tag);
        } else if (selected.getParent() != null) {
            NbtPath path = documentPath(selected);
            insert(path.parent(), path.index() + 1, name, tag);
        }
    }

    /**
     * Sets what adds notes to the rows, and redraws them.
     *
     * @param annotator creates the note for each row
     */
    public void setAnnotator(NbtAnnotator annotator) {
        this.annotator = Objects.requireNonNull(annotator, "annotator");
        treeView.refresh();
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
        TreeItem<NbtNode> selected = selectedItem();
        return selected == null ? null : selected.getValue().tag();
    }

    private @Nullable TreeItem<NbtNode> selectedItem() {
        if (getCenter() != treeView)
            return null;

        TreeItem<NbtNode> selected = treeView.getSelectionModel().getSelectedItem();
        return selected instanceof ShowMoreItem ? null : selected;
    }

    /**
     * Makes the viewer edit the documents reported by a host. Call once, before the host loads its file.
     *
     * @param host receives edits and resolves external changes
     */
    public void setHost(NbtContentHost host) {
        this.host = Objects.requireNonNull(host, "host");
        var editValue = new LocalizedMenuItem("railroad.nbt.edit.value");
        editValue.setOnAction(_ -> editValue(selectedItem()));
        var rename = new LocalizedMenuItem("railroad.nbt.edit.rename");
        rename.setOnAction(_ -> editName(selectedItem()));
        var add = new LocalizedMenu("railroad.nbt.edit.add");
        var delete = new LocalizedMenuItem("railroad.nbt.edit.delete");
        delete.setOnAction(_ -> delete(selectedItem()));
        var cut = new LocalizedMenuItem("railroad.menu.edit.cut");
        cut.setOnAction(_ -> cutSelected());
        var paste = new LocalizedMenuItem("railroad.menu.edit.paste");
        paste.setOnAction(_ -> paste());
        contextMenu.getItems().addFirst(cut);
        contextMenu.getItems().addAll(paste, new SeparatorMenuItem(), editValue, rename, add, delete);
        contextMenu.addEventHandler(WindowEvent.WINDOW_SHOWING, _ -> {
            TreeItem<NbtNode> selected = selectedItem();
            cut.setDisable(!canCutSelected());
            paste.setDisable(!canPaste());
            editValue.setDisable(!canEditValue(selected));
            rename.setDisable(!canRename(selected));
            delete.setDisable(!canDelete(selected));
            add.getItems().setAll(addableTypes(selected).stream().map(type -> {
                var item = new MenuItem(type.displayName());
                item.setOnAction(_ -> add(selected, type));
                return item;
            }).toList());
            add.setDisable(add.getItems().isEmpty());
        });
    }

    /**
     * Returns whether {@link #undo()} has a change to revert.
     *
     * @return true if the shown document was edited
     */
    public boolean canUndo() {
        return document != null && document.canUndo();
    }

    /**
     * Returns whether {@link #redo()} has a change to apply again.
     *
     * @return true if an edit of the shown document was undone
     */
    public boolean canRedo() {
        return document != null && document.canRedo();
    }

    /**
     * Reverts the latest edit, if any.
     */
    public void undo() {
        if (canUndo()) {
            change(document::undo);
        }
    }

    /**
     * Applies the latest undone edit again, if any.
     */
    public void redo() {
        if (canRedo()) {
            change(document::redo);
        }
    }

    private boolean change(Runnable change) {
        try {
            change.run();
        } catch (NbtEditException exception) {
            showError(exception.getMessage());
            return false;
        }

        showTree(document.root());
        return true;
    }

    private boolean isEditable(@Nullable TreeItem<NbtNode> item) {
        if (document == null || item == null)
            return false;

        for (TreeItem<NbtNode> parent = item.getParent(); parent != null; parent = parent.getParent()) {
            if (!(parent.getValue().tag() instanceof NbtContainer))
                return false;
        }

        return true;
    }

    private boolean canEditValue(@Nullable TreeItem<NbtNode> item) {
        return isEditable(item) && NbtTagTypeRegistry.findByTag(item.getValue().tag()).editor() != null;
    }

    private boolean canRename(@Nullable TreeItem<NbtNode> item) {
        if (!isEditable(item))
            return false;

        NbtPath path = documentPath(item);
        return !path.equals(NbtPath.ROOT) && document.get(path.parent()) instanceof NbtContainer container
            && container.named();
    }

    private boolean canDelete(@Nullable TreeItem<NbtNode> item) {
        return isEditable(item) && item.getParent() != null;
    }

    private List<NbtTagTypeDefinition<?>> addableTypes(@Nullable TreeItem<NbtNode> item) {
        if (!isEditable(item) || !(item.getValue().tag() instanceof NbtContainer container))
            return List.of();

        List<NbtTagTypeDefinition<?>> types = new ArrayList<>();
        for (NbtTagTypeDefinition<?> type : NbtTagTypeRegistry.values()) {
            if (type.display() && type.defaultValueSupplier() != null && container.accepts(type)) {
                types.add(type);
            }
        }

        types.sort(Comparator.comparing(NbtTagTypeDefinition::id));
        return types;
    }

    private void add(TreeItem<NbtNode> parent, NbtTagTypeDefinition<?> type) {
        NbtPath path = documentPath(parent);
        NbtContainer container = (NbtContainer) parent.getValue().tag();
        if (insert(path, container.size(), null, type.defaultValueSupplier().get()) && !container.named()
            && canEditValue(selectedItem())) {
            editValue(selectedItem());
        }
    }

    private boolean insert(NbtPath parent, int index, @Nullable String preferredName, NbtTag tag) {
        NbtContainer container = (NbtContainer) document.get(parent);
        String base = preferredName == null ? L18n.localize("railroad.nbt.edit.new_name") : preferredName;
        String name = container.named() ? unusedName(container, base) : null;
        if (!change(() -> document.insert(parent, index, name, tag)))
            return false;

        TreeItem<NbtNode> added = select(parent.child(index));
        if (name != null && preferredName == null) {
            editName(added);
        }

        return true;
    }

    private static String unusedName(NbtContainer container, String base) {
        Set<String> used = container.children().keySet();
        String name = base;
        for (int suffix = 2; used.contains(name); suffix++) {
            name = base + suffix;
        }

        return name;
    }

    private void delete(TreeItem<NbtNode> item) {
        NbtPath path = documentPath(item);
        if (!change(() -> document.remove(path)))
            return;

        int remaining = ((NbtContainer) document.get(path.parent())).size();
        select(remaining == 0 ? path.parent() : path.parent().child(Math.min(path.index(), remaining - 1)));
    }

    private void editValue(TreeItem<NbtNode> item) {
        NbtTag tag = item.getValue().tag();
        NbtValueEditor<?> editor = NbtTagTypeRegistry.findByTag(tag).createEditor(tag);
        startEditing(new Editing(item, editor.node(), false, () -> {
            NbtTag entered = editor.value();
            if (entered.equals(tag))
                return false;

            document.replace(documentPath(item), entered);
            return true;
        }));
    }

    private void editName(TreeItem<NbtNode> item) {
        NbtPath path = documentPath(item);
        var field = new TextField(name(path));
        String initialText = field.getText();
        startEditing(new Editing(item, field, true, () -> {
            String entered = field.getText();
            if (entered.equals(initialText))
                return false;

            document.rename(path, entered);
            item.setValue(new NbtNode(item.getParent() == null ? rootLabel(entered) : entered,
                item.getValue().tag()));
            return true;
        }));
    }

    private String name(NbtPath path) {
        return document.get(path.parent()).children().keySet().stream().skip(path.index()).findFirst().orElseThrow();
    }

    private void showError(@Nullable String message) {
        TreeItem<NbtNode> selected = selectedItem();
        if (rowError == null && (message == null || selected == null))
            return;

        rowError = message == null || selected == null ? null : new RowError(selected, message);
        treeView.refresh();
    }

    private void startEditing(Editing started) {
        if (editing != null && !finishEditing(false))
            return;

        editing = started;
        started.node.getStyleClass().add("nbt-editor");
        started.node.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER) {
                finishEditing(true);
                event.consume();
            } else if (event.getCode() == KeyCode.ESCAPE) {
                cancelEditing(true);
                event.consume();
            }
        });

        started.node.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (!event.isShortcutDown()) {
                event.consume();
            }
        });

        treeView.refresh();
        treeView.applyCss();
        treeView.layout();
        started.node.requestFocus();
        if (started.node instanceof TextField field) {
            field.selectAll();
        }

        started.node.focusWithinProperty().addListener((_, _, focused) -> {
            boolean windowFocused = getScene() != null && getScene().getWindow() != null
                && getScene().getWindow().isFocused();
            if (!focused && windowFocused && editing == started && !finishEditing(false)) {
                cancelEditing(false);
            }
        });
    }

    private boolean finishEditing(boolean focusTree) {
        Editing finished = editing;
        boolean changed;
        try {
            changed = finished.apply.getAsBoolean();
        } catch (NbtEditException exception) {
            finished.showError(exception.getMessage());
            return false;
        }

        if (changed) {
            showTree(document.root());
            if (focusTree) {
                treeView.requestFocus();
            }
        } else {
            cancelEditing(focusTree);
        }

        return true;
    }

    private void cancelEditing(boolean focusTree) {
        editing = null;
        treeView.refresh();
        if (focusTree) {
            treeView.requestFocus();
        }
    }

    private NbtPath documentPath(TreeItem<NbtNode> item) {
        TreeItem<NbtNode> parent = item.getParent();
        return parent == null
            ? rootPath(document.root())
            : documentPath(parent).child(parent.getChildren().indexOf(item));
    }

    private TreeItem<NbtNode> select(NbtPath path) {
        TreeItem<NbtNode> item = treeView.getRoot();
        List<Integer> indexes = path.indexes();
        for (int index : indexes.subList(rootPath(document.root()).indexes().size(), indexes.size())) {
            item.setExpanded(true);
            ((NbtTreeItem) item).showPagesUpTo(index + 1);
            item = item.getChildren().get(index);
        }

        treeView.getSelectionModel().select(item);
        treeView.scrollTo(Math.max(treeView.getRow(item) - 3, 0));
        return item;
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
        JavaFXUtils.runOnApplicationThread(() -> {
            document = host == null ? null : new NbtDocument(root, host::edit);
            showTree(root);
        });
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
    public void beforeSave() {
        if (editing != null) {
            finishEditing(editing.node.isFocusWithin());
        }
    }

    @Override
    public void externalChangeShown(byte[] disk) {
        if (externalChangeDialog == null) {
            externalChangeDialog = new ExternalChangeDialog(this, host.backing().getFilePath(), "",
                () -> host.backing().resolveExternalChange(true), () -> host.backing().resolveExternalChange(false));
        }

        externalChangeDialog.update(() -> document == null ? "" : toSnbt(document.root(), new SnbtFormat(true)), () -> {
            try {
                return toSnbt(NbtParser.parse(disk), new SnbtFormat(true));
            } catch (NbtParseException exception) {
                return L18n.localize("railroad.nbt.viewer.invalid", describe(exception));
            }
        });
    }

    @Override
    public void externalChangeClosed() {
        if (externalChangeDialog != null) {
            externalChangeDialog.close();
            externalChangeDialog = null;
        }
    }

    private void showTree(NbtTag root) {
        editing = null;
        rowError = null;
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

    private static DataFormat format(String mimeType) {
        DataFormat existing = DataFormat.lookupMimeType(mimeType);
        return existing == null ? new DataFormat(mimeType) : existing;
    }

    /**
     * Escapes the control characters that SNBT for older versions contains, because the system clipboard can replace
     * line breaks in plain text.
     */
    private String toExactSnbt(NbtTag tag) {
        return CONTROL_CHARACTER.matcher(toSnbt(tag, new SnbtFormat(false, targetVersion.get())))
            .replaceAll(match -> String.format("\\\\x%02x", (int) match.group().charAt(0)));
    }

    private static String toSnbt(NbtTag tag, SnbtFormat format) {
        var snbt = new StringBuilder();
        tag.writeSnbt(snbt, 0, format);
        return snbt.toString();
    }

    private void showMessage(Label message) {
        editing = null;
        document = null;
        message.getStyleClass().add("nbt-viewer-message");
        message.setWrapText(true);
        message.setTextAlignment(TextAlignment.CENTER);
        message.setMaxWidth(Double.MAX_VALUE);
        message.setAlignment(Pos.CENTER);
        setCenter(message);
    }

    private static NbtNode rootNode(NbtTag root) {
        if (rootPath(root).equals(NbtPath.ROOT))
            return new NbtNode(rootLabel(""), root);

        Map.Entry<String, NbtTag> entry = root.children().entrySet().iterator().next();
        return new NbtNode(rootLabel(entry.getKey()), entry.getValue());
    }

    private static NbtPath rootPath(NbtTag root) {
        return root.children().size() == 1 ? NbtPath.ROOT.child(0) : NbtPath.ROOT;
    }

    private static String rootLabel(String name) {
        return name.isEmpty() ? L18n.localize("railroad.nbt.viewer.root") : name;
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
            nbtItem.showPagesUpTo(Math.max(shown, 1));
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

        private void showPagesUpTo(int count) {
            showAtLeast(Math.ceilDiv(count, PAGE_SIZE) * PAGE_SIZE);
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

    private record RowError(TreeItem<NbtNode> item, String message) {
    }

    private static final class Editing {
        private final TreeItem<NbtNode> item;
        private final Node node;
        private final boolean editsName;
        private final BooleanSupplier apply;
        private final Label error = new Label();

        private Editing(TreeItem<NbtNode> item, Node node, boolean editsName, BooleanSupplier apply) {
            this.item = item;
            this.node = node;
            this.editsName = editsName;
            this.apply = apply;
            error.getStyleClass().add("nbt-edit-error");
        }

        private void showError(String message) {
            error.setText(message);
            node.pseudoClassStateChanged(INVALID, true);
        }
    }

    private final class NbtTreeCell extends TreeCell<NbtNode> {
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
                } else if (event.getButton() == MouseButton.PRIMARY && event.getClickCount() == 2
                    && canEditValue(getTreeItem()) && (editing == null || editing.item != getTreeItem())) {
                    editValue(getTreeItem());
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
            if (editing != null && editing.item == getTreeItem()) {
                if (editing.editsName) {
                    row.getChildren().remove(name);
                }

                row.getChildren().addAll(editing.node, editing.error);
                setGraphic(row);
                return;
            }

            Node value = item.tag().render();
            if (value != null) {
                row.getChildren().add(value);
            }

            List<String> path = path(getTreeItem());
            Node note = annotator.annotate(path.subList(1, path.size()), item.tag());
            if (note != null) {
                row.getChildren().add(note);
            }

            if (rowError != null && rowError.item() == getTreeItem()) {
                var error = new Label(rowError.message());
                error.getStyleClass().add("nbt-edit-error");
                row.getChildren().add(error);
            }

            setGraphic(row);
        }
    }
}
