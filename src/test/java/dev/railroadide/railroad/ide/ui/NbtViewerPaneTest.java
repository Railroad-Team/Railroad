package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.language.EditorOpenView;
import dev.railroadide.railroad.ide.language.impl.NbtLanguageSupport;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.editor.EditorFileBacking;
import dev.railroadide.railroad.ide.ui.editor.FileBackedEditor;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.localization.Languages;
import dev.railroadide.railroad.minecraft.nbt.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.DataFormat;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

public class NbtViewerPaneTest {
    private static final String NOTHING_COPIED = "nothing copied";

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
    public void showsTheRootCompoundExpandedWithItsEntriesInFileOrder() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                TreeView<NbtViewerPane.NbtNode> tree = pane(view).treeView();
                assertSame(tree, pane(view).getCenter());
                TreeItem<NbtViewerPane.NbtNode> root = tree.getRoot();
                assertEquals("Level", root.getValue().label());
                assertTrue(root.isExpanded());
                List<String> labels = root.getChildren().stream().map(child -> child.getValue().label()).toList();
                assertEquals(32, labels.size());
                assertEquals(List.of("byteMax", "byteMin", "shortMax"), labels.subList(0, 3));
                assertEquals("deep", labels.getLast());
                assertTrue(labels.contains(""));
                assertTrue(child(root, "emptyListOfEnd").isLeaf());
                assertTrue(child(root, "emptyCompound").isLeaf());
                assertFalse(child(root, "listOfLists").isLeaf());
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void rendersValuesBesideTheirNamesWithAnIcon() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = pane(view);
                new Scene(pane, 600, 2000);
                pane.applyCss();
                pane.layout();
                List<HBox> rows = pane.treeView().lookupAll(".tree-cell").stream()
                    .map(node -> ((TreeCell<?>) node).getGraphic()).filter(HBox.class::isInstance)
                    .map(HBox.class::cast).toList();
                List<String> texts = rows.stream().map(row -> row.getChildren().stream()
                    .filter(Label.class::isInstance).map(label -> ((Label) label).getText())
                    .collect(Collectors.joining(" "))).toList();
                assertTrue(texts.contains("Level: 32"), texts.toString());
                assertTrue(texts.contains("byteMin: -128"), texts.toString());
                assertTrue(texts.contains("longMax: 9223372036854775807"), texts.toString());
                assertTrue(texts.contains("modifiedUtf8: null:\u0000 euro:€ emoji:😀"),
                    texts.toString());
                assertTrue(texts.contains("byteArray: 1000"), texts.toString());
                assertTrue(texts.contains("emptyCompound: 0"), texts.toString());
                assertTrue(rows.stream().allMatch(row -> row.getChildren().getFirst() instanceof ImageView icon
                    && icon.getImage() != null));
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void listsArrayAndListElementsByIndex() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                TreeItem<NbtViewerPane.NbtNode> root = pane(view).treeView().getRoot();
                TreeItem<NbtViewerPane.NbtNode> array = child(root, "byteArray");
                assertEquals(101, array.getChildren().size());
                assertEquals("[99]", array.getChildren().get(99).getValue().label());
                assertEquals("[...]", array.getChildren().getLast().getValue().label());
                assertTrue(array.getChildren().getFirst().isLeaf());
                assertEquals(List.of("[0]", "[1]", "[2]", "[3]", "[4]"),
                    child(root, "intArray").getChildren().stream().map(item -> item.getValue().label()).toList());
                TreeItem<NbtViewerPane.NbtNode> lists = child(root, "listOfLists");
                assertEquals(List.of("[0]", "[1]", "[2]"),
                    lists.getChildren().stream().map(item -> item.getValue().label()).toList());
                assertTrue(child(lists, "[1]").isLeaf());
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void showsTheNextHundredChildrenWhenTheShowMoreRowIsActivated() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = pane(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                TreeItem<NbtViewerPane.NbtNode> array = child(tree.getRoot(), "byteArray");
                array.setExpanded(true);
                tree.getSelectionModel().select(array.getChildren().getLast());
                tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false,
                    false));
                assertEquals(201, array.getChildren().size());
                assertEquals("[100]", tree.getSelectionModel().getSelectedItem().getValue().label());

                new Scene(pane, 600, 400);
                for (int page = 2; page < 10; page++) {
                    tree.scrollTo(tree.getRow(array.getChildren().getLast()));
                    pane.applyCss();
                    pane.layout();
                    TreeCell<?> more = pane.lookupAll(".tree-cell").stream().map(node -> (TreeCell<?>) node)
                        .filter(cell -> cell.getTreeItem() == array.getChildren().getLast()).findFirst()
                        .orElseThrow();
                    more.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                        false, false, false, false, true, false, false, true, false, false, null));
                }

                assertEquals(1000, array.getChildren().size());
                assertEquals("[999]", array.getChildren().getLast().getValue().label());
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void showsAMessageForInvalidAndMissingFiles() throws Exception {
        EditorOpenView invalid = open(Files.write(tempDirectory.resolve("broken.dat"), fixture("truncated.nbt")));
        EditorOpenView missing = open(tempDirectory.resolve("missing.dat"));
        try {
            onFxThread(() -> {
                for (EditorOpenView view : List.of(invalid, missing)) {
                    Label message = assertInstanceOf(Label.class, pane(view).getCenter());
                    assertTrue(message.getStyleClass().contains("nbt-viewer-message"));
                    assertNull(pane(view).treeView().getRoot());
                }

                return null;
            });
        } finally {
            close(invalid);
            close(missing);
        }
    }

    @Test
    public void keepsExpandedAndSelectedTagsWhenAnExternalChangeReloads() throws Exception {
        byte[] original = fixture("all_tags.uncompressed.nbt");
        Path file = Files.write(tempDirectory.resolve("level.dat"), original);
        EditorOpenView view = open(file);
        try {
            onFxThread(() -> {
                TreeView<NbtViewerPane.NbtNode> tree = pane(view).treeView();
                TreeItem<NbtViewerPane.NbtNode> nested = child(tree.getRoot(), "nested compound test");
                nested.setExpanded(true);
                TreeItem<NbtViewerPane.NbtNode> array = child(tree.getRoot(), "byteArray");
                array.setExpanded(true);
                tree.getSelectionModel().select(array.getChildren().getLast());
                tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false,
                    false));
                tree.getSelectionModel().select(child(nested, "egg"));
                return null;
            });

            Files.write(file, replace(original, "Eggbert", "Eggbart"));
            TreeItem<NbtViewerPane.NbtNode> previousRoot = onFxThread(() -> {
                TreeItem<NbtViewerPane.NbtNode> root = pane(view).treeView().getRoot();
                handleExternalChange(view.fileEditor());
                return root;
            });

            await(() -> pane(view).treeView().getRoot() != previousRoot);

            onFxThread(() -> {
                TreeView<NbtViewerPane.NbtNode> tree = pane(view).treeView();
                TreeItem<NbtViewerPane.NbtNode> nested = child(tree.getRoot(), "nested compound test");
                assertTrue(tree.getRoot().isExpanded());
                assertTrue(nested.isExpanded());
                TreeItem<NbtViewerPane.NbtNode> egg = tree.getSelectionModel().getSelectedItem();
                assertSame(child(nested, "egg"), egg);
                assertFalse(egg.isExpanded());
                assertTrue(child(egg, "name").getValue().tag().toString().contains("Eggbart"));
                TreeItem<NbtViewerPane.NbtNode> array = child(tree.getRoot(), "byteArray");
                assertTrue(array.isExpanded());
                assertEquals(201, array.getChildren().size());
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void copiesTheSelectedTagAsCompactOrFormattedSnbt() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = pane(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(child(tree.getRoot(), "byteMin"));
                assertEquals("-128b", copied(() -> pane.copySelected(false)));

                tree.getSelectionModel().select(child(tree.getRoot(), "listOfStrings"));
                assertEquals("[\"a\",\"b\",\"\"]", copied(() -> pane.copySelected(false)));
                assertEquals("[\n  \"a\",\n  \"b\",\n  \"\"\n]", copied(() -> pane.copySelected(true)));
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void copiesTheRootAsSnbtThatParsesBackToTheSameEntries() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = pane(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(tree.getRoot());
                List<String> labels = tree.getRoot().getChildren().stream()
                    .map(child -> child.getValue().label())
                    .toList();
                for (boolean prettyPrint : new boolean[]{false, true}) {
                    NbtTag.CompoundTag copied = assertInstanceOf(NbtTag.CompoundTag.class,
                        SnbtParser.parse(copied(() -> pane.copySelected(prettyPrint))));
                    assertEquals(labels, List.copyOf(copied.entries().keySet()));
                }

                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void copiesWithTheContextMenuAndTheCopyShortcut() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = pane(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(child(tree.getRoot(), "intArray"));
                ContextMenu menu = tree.getContextMenu();
                assertEquals(2, menu.getItems().size());
                assertEquals("[I;0,1,-1,2147483647,-2147483648]", copied(() -> menu.getItems().get(0).fire()));
                assertEquals("[I; 0, 1, -1, 2147483647, -2147483648]",
                    copied(() -> menu.getItems().get(1).fire()));

                boolean mac = System.getProperty("os.name").startsWith("Mac");
                assertEquals("[I;0,1,-1,2147483647,-2147483648]", copied(() -> tree.fireEvent(
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.C, false, !mac, false, mac))));
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void copiesNothingFromTheShowMoreRow() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = pane(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                TreeItem<NbtViewerPane.NbtNode> array = child(tree.getRoot(), "byteArray");
                array.setExpanded(true);
                tree.getSelectionModel().select(array.getChildren().getLast());
                assertEquals(NOTHING_COPIED, copied(() -> pane.copySelected(false)));

                ContextMenu menu = tree.getContextMenu();
                menu.getOnShowing().handle(new WindowEvent(menu, WindowEvent.WINDOW_SHOWING));
                assertTrue(menu.getItems().stream().allMatch(MenuItem::isDisable));

                tree.getSelectionModel().select(array);
                menu.getOnShowing().handle(new WindowEvent(menu, WindowEvent.WINDOW_SHOWING));
                assertTrue(menu.getItems().stream().noneMatch(MenuItem::isDisable));
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void sharesOneIconImagePerTagType() throws Exception {
        onFxThread(() -> {
            assertSame(new NbtTag.ByteTag((byte) 1).icon(), new NbtTag.ByteTag((byte) 2).icon());
            assertSame(new NbtTag.IntArrayTag(new int[0]).icon(), new NbtTag.LongArrayTag(new long[0]).icon());
            assertNotSame(new NbtTag.ByteTag((byte) 1).icon(), new NbtTag.ShortTag((short) 1).icon());
            return null;
        });
    }

    @Test
    public void describesListsByTheirSizeAndElementType() throws Exception {
        L18n.loadLanguage(Languages.EN_US);
        onFxThread(() -> {
            assertEquals("1 × Compound", listText(NbtTagType.COMPOUND, new NbtTag.CompoundTag(Map.of())));
            assertEquals("2 × Int Array", listText(NbtTagType.INT_ARRAY, new NbtTag.IntArrayTag(new int[0]),
                new NbtTag.IntArrayTag(new int[0])));
            assertEquals("0", listText(NbtTagType.END));
            return null;
        });

        assertEquals("Plugin Type", new NbtTagTypeDefinition<>((byte) 100, NbtTag.EndTag.class, "Plugin Type",
            _ -> NbtTag.EndTag.readFromNbt()).displayName());
    }

    private static String listText(NbtTagType type, NbtTag... entries) {
        return assertInstanceOf(Label.class, new NbtTag.ListTag(type.getId(), List.of(entries)).render()).getText();
    }

    /**
     * Runs a copy action and returns what it put on the clipboard, restoring the clipboard's previous text after.
     */
    private static String copied(Runnable action) {
        Clipboard clipboard = Clipboard.getSystemClipboard();
        String previous = clipboard.getString();
        try {
            clipboard.setContent(Map.of(DataFormat.PLAIN_TEXT, NOTHING_COPIED));
            action.run();
            return clipboard.getString();
        } finally {
            if (previous != null) {
                clipboard.setContent(Map.of(DataFormat.PLAIN_TEXT, previous));
            }
        }
    }

    @Test
    public void showsEntriesAddedByAReloadWithoutShowingMore() throws Exception {
        onFxThread(() -> {
            var viewer = new NbtViewerPane();
            for (int size : List.of(1, 3, 0, 2)) {
                viewer.contentParsed(compound(size));
                assertEquals(size, viewer.treeView().getRoot().getChildren().size());
            }

            viewer.contentParsed(compound(150));
            assertEquals(101, viewer.treeView().getRoot().getChildren().size());
            return null;
        });
    }

    private static NbtTag compound(int size) {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        for (int index = 0; index < size; index++) {
            entries.put("entry" + index, new NbtTag.StringTag("value"));
        }

        return new NbtTag.CompoundTag(Map.of("", new NbtTag.CompoundTag(entries)));
    }

    private static EditorOpenView open(Path file) throws Exception {
        EditorOpenView view = onFxThread(
            () -> NbtLanguageSupport.INSTANCE.open(null, DocumentId.create(), file));
        await(() -> pane(view).getCenter() != null);
        return view;
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        Callable<Boolean> check = condition::getAsBoolean;
        while (!onFxThread(check)) {
            assertTrue(System.nanoTime() < deadline, "Timed out");
            Thread.sleep(5);
        }
    }

    private static NbtViewerPane pane(EditorOpenView view) {
        return assertInstanceOf(NbtViewerPane.class, view.content());
    }

    private static TreeItem<NbtViewerPane.NbtNode> child(TreeItem<NbtViewerPane.NbtNode> parent, String label) {
        return parent.getChildren().stream().filter(item -> item.getValue().label().equals(label)).findFirst()
            .orElseThrow(() -> new AssertionError("No child " + label));
    }

    private static void close(EditorOpenView view) throws Exception {
        onFxThread(() -> {
            FileBackedEditor editor = view.fileEditor();
            editor.discardChangesOnClose();
            editor.close();
            return null;
        });
    }

    private static byte[] fixture(String name) throws Exception {
        try (InputStream input = NbtViewerPaneTest.class.getResourceAsStream("/nbt/" + name)) {
            assertNotNull(input, name);
            return input.readAllBytes();
        }
    }

    private static byte[] replace(byte[] content, String target, String replacement) {
        byte[] from = target.getBytes(StandardCharsets.UTF_8);
        byte[] to = replacement.getBytes(StandardCharsets.UTF_8);
        assertEquals(from.length, to.length);
        byte[] result = content.clone();
        for (int index = 0; index <= result.length - from.length; index++) {
            boolean matches = true;
            for (int offset = 0; offset < from.length && matches; offset++) {
                matches = result[index + offset] == from[offset];
            }

            if (matches) {
                System.arraycopy(to, 0, result, index, to.length);
                return result;
            }
        }

        throw new AssertionError("Fixture does not contain " + target);
    }

    private static void handleExternalChange(FileBackedEditor editor) throws ReflectiveOperationException {
        Method method = EditorFileBacking.class.getDeclaredMethod("handleExternalChange", Path.class);
        method.setAccessible(true);
        method.invoke(editor, editor.getFilePath());
    }

    private static <T> T onFxThread(Callable<T> action) throws Exception {
        var task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
