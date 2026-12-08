package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.project.RailroadProject;
import javafx.scene.image.WritableImage;
import java.util.concurrent.atomic.AtomicReference;
import dev.railroadide.railroad.ide.WorkspaceModes;
import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Menu;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.stage.Window;
import dev.railroadide.railroad.ide.language.EditorOpenView;
import dev.railroadide.railroad.ide.language.impl.NbtLanguageSupport;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.editor.EditorFileBacking;
import dev.railroadide.railroad.ide.ui.editor.FileBackedEditor;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.localization.Languages;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.theme.ThemeManager;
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
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    public void showsTheNotesOfTheAnnotatorAfterTheValues() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"),
            fixture("all_tags.uncompressed.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                assertTrue(pane.lookupAll(".test-note").isEmpty());
                pane.setAnnotator((path, tag) -> path.isEmpty() || path.equals(List.of("byteMin"))
                    ? NbtTag.defaultRender(path + " " + tag.getClass().getSimpleName(), "test-note")
                    : null);
                layout(pane);
                assertEquals(Set.of("[] CompoundTag", "[byteMin] ByteTag"), pane.lookupAll(".test-note").stream()
                    .map(note -> ((Label) note).getText()).collect(Collectors.toSet()));
                assertTrue(pane.lookupAll(".test-note").stream()
                    .allMatch(note -> ((HBox) note.getParent()).getChildren().getLast() == note));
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
                    CompoundTag copied = assertInstanceOf(CompoundTag.class,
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
                assertEquals("[I;0,1,-1,2147483647,-2147483648]", copied(() -> menu.getItems().get(1).fire()));
                assertEquals("[I; 0, 1, -1, 2147483647, -2147483648]",
                    copied(() -> menu.getItems().get(2).fire()));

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
                assertTrue(menu.getItems().stream().skip(1).limit(2).allMatch(MenuItem::isDisable));

                tree.getSelectionModel().select(array);
                menu.getOnShowing().handle(new WindowEvent(menu, WindowEvent.WINDOW_SHOWING));
                assertTrue(menu.getItems().stream().skip(1).limit(2).noneMatch(MenuItem::isDisable));
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void sharesOneIconImagePerTagType() throws Exception {
        onFxThread(() -> {
            assertSame(new ByteTag((byte) 1).icon(), new ByteTag((byte) 2).icon());
            assertSame(new IntArrayTag(new int[0]).icon(), new LongArrayTag(new long[0]).icon());
            assertNotSame(new ByteTag((byte) 1).icon(), new ShortTag((short) 1).icon());
            return null;
        });
    }

    @Test
    public void describesListsByTheirSizeAndElementType() throws Exception {
        onFxThread(() -> {
            L18n.loadLanguage(Languages.EN_US);
            assertEquals("1 × Compound", listText(NbtTagType.COMPOUND, new CompoundTag(Map.of())));
            assertEquals("2 × Int Array", listText(NbtTagType.INT_ARRAY, new IntArrayTag(new int[0]),
                new IntArrayTag(new int[0])));
            assertEquals("0", listText(NbtTagType.END));
            return null;
        });

        assertEquals("Plugin Type", new NbtTagTypeDefinition<>((byte) 100, EndTag.class, "Plugin Type",
            _ -> EndTag.readFromNbt()).displayName());
    }

    @Test
    public void editsAValueInPlaceAndSavesIt() throws Exception {
        Path file = Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt"));
        EditorOpenView view = open(file);
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(child(tree.getRoot(), "byteMin"));
                press(tree, KeyCode.ENTER);
                TextField field = editor(pane);
                assertEquals("-128", field.getText());
                field.setText("200");
                press(field, KeyCode.ENTER);
                assertSame(field, editor(pane));
                assertFalse(((Label) pane.lookup(".nbt-edit-error")).getText().isEmpty());
                assertFalse(pane.canUndo());

                field.setText("42");
                press(field, KeyCode.ENTER);
                layout(pane);
                assertNull(pane.lookup(".nbt-editor"));
                assertEquals("byteMin", tree.getSelectionModel().getSelectedItem().getValue().label());
                assertEquals(new ByteTag((byte) 42), child(tree.getRoot(), "byteMin").getValue().tag());
                assertTrue(view.fileEditor().saveNow());
                return null;
            });

            assertTrue(NbtParser.parse(Files.readAllBytes(file)).toString().contains("byteMin: ByteTag(42)"));
        } finally {
            close(view);
        }
    }

    @Test
    public void keepsTheValueWhenEditingIsCancelledOrNothingChanged() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                TreeItem<NbtViewerPane.NbtNode> item = child(tree.getRoot(), "modifiedUtf8");
                for (KeyCode end : List.of(KeyCode.ENTER, KeyCode.ESCAPE)) {
                    tree.getSelectionModel().select(item);
                    press(tree, KeyCode.ENTER);
                    if (end == KeyCode.ESCAPE) {
                        editor(pane).setText("changed");
                    }

                    press(editor(pane), end);
                    layout(pane);
                    assertNull(pane.lookup(".nbt-editor"));
                    assertSame(item, child(tree.getRoot(), "modifiedUtf8"));
                    assertFalse(pane.canUndo());
                }

                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void renamesAddsAndDeletesTagsWithUndo() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                child(tree.getRoot(), "nested compound test").setExpanded(true);
                tree.getSelectionModel().select(child(tree.getRoot(), "nested compound test"));
                press(tree, KeyCode.F2);
                editor(pane).setText("byteMin");
                press(editor(pane), KeyCode.ENTER);
                editor(pane).setText("nested");
                press(editor(pane), KeyCode.ENTER);
                layout(pane);
                TreeItem<NbtViewerPane.NbtNode> nested = child(tree.getRoot(), "nested");
                assertSame(nested, tree.getSelectionModel().getSelectedItem());
                assertTrue(nested.isExpanded());
                int size = nested.getChildren().size();

                Menu add = (Menu) menuItem(tree, 7);
                assertEquals(NbtTagType.values().length - 1, add.getItems().size());
                add.getItems().get(2).fire();
                layout(pane);
                press(editor(pane), KeyCode.ESCAPE);
                TreeItem<NbtViewerPane.NbtNode> added = tree.getSelectionModel().getSelectedItem();
                assertEquals(new IntTag(0), added.getValue().tag());
                assertEquals(size + 1, added.getParent().getChildren().size());

                press(tree, KeyCode.DELETE);
                assertEquals(size, child(tree.getRoot(), "nested").getChildren().size());
                assertSame(child(tree.getRoot(), "nested").getChildren().getLast(),
                    tree.getSelectionModel().getSelectedItem());

                pane.undo();
                assertEquals(size + 1, child(tree.getRoot(), "nested").getChildren().size());
                pane.undo();
                pane.undo();
                assertFalse(pane.canUndo());
                assertEquals(size, child(tree.getRoot(), "nested compound test").getChildren().size());
                pane.redo();
                child(tree.getRoot(), "nested");
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void protectsTheRootAndKeepsListsToOneType() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(tree.getRoot());
                assertTrue(menuItem(tree, 8).isDisable());
                assertFalse(menuItem(tree, 6).isDisable());
                press(tree, KeyCode.DELETE);
                assertFalse(pane.canUndo());

                tree.getSelectionModel().select(child(tree.getRoot(), "byteArray"));
                assertTrue(menuItem(tree, 5).isDisable());
                Menu add = (Menu) menuItem(tree, 7);
                assertEquals(1, add.getItems().size());
                add.getItems().getFirst().fire();
                assertEquals("[1000]", tree.getSelectionModel().getSelectedItem().getValue().label());
                press(editor(pane), KeyCode.ESCAPE);
                assertTrue(menuItem(tree, 6).isDisable());
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void asksBeforeAnExternalChangeReplacesEdits() throws Exception {
        WorkspaceModes.initialize();
        for (boolean reload : new boolean[]{true, false}) {
            byte[] original = fixture("all_tags.uncompressed.nbt");
            Path file = Files.write(tempDirectory.resolve("level.dat"), original);
            EditorOpenView view = open(file);
            try {
                Stage owner = onFxThread(() -> {
                    NbtViewerPane pane = show(view);
                    Platform.setImplicitExit(false);
                    ThemeManager.init();
                    var stage = new Stage();
                    stage.setOpacity(0);
                    stage.setScene(pane.getScene());
                    stage.show();
                    TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                    tree.getSelectionModel().select(child(tree.getRoot(), "byteMin"));
                    press(tree, KeyCode.DELETE);
                    Files.write(file, replace(original, "Eggbert", "Eggbart"));
                    handleExternalChange(view.fileEditor());
                    return stage;
                });

                await(() -> ownedBy(owner) != null);
                Stage shown = onFxThread(() -> ownedBy(owner));
                onFxThread(() -> {
                    assertTrue(pane(view).canUndo());
                    List<Button> buttons = shown.getScene().getRoot().lookupAll(".button").stream()
                        .filter(Button.class::isInstance).map(Button.class::cast).toList();
                    buttons.get(2).fire();
                    buttons.get(reload ? 0 : 1).fire();
                    return null;
                });

                await(() -> !shown.isShowing() && pane(view).canUndo() != reload);
                onFxThread(() -> {
                    owner.close();
                    return null;
                });

                String saved = NbtParser.parse(Files.readAllBytes(file)).toString();
                assertEquals(reload, saved.contains("Eggbart"));
                assertEquals(reload, saved.contains("byteMin"));
            } finally {
                close(view);
            }
        }
    }

    @Test
    public void savesTheFieldThatIsStillOpen() throws Exception {
        Path file = Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt"));
        EditorOpenView view = open(file);
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(child(tree.getRoot(), "byteMin"));
                press(tree, KeyCode.ENTER);
                editor(pane).setText("42");
                assertTrue(view.fileEditor().saveNow());
                layout(pane);
                assertNull(pane.lookup(".nbt-editor"));
                assertTrue(NbtParser.parse(Files.readAllBytes(file)).toString().contains("byteMin: ByteTag(42)"));

                press(tree, KeyCode.ENTER);
                TextField field = editor(pane);
                field.setText("200");
                view.fileEditor().saveNow();
                layout(pane);
                assertSame(field, editor(pane));
                assertEquals("200", field.getText());
                assertTrue(NbtParser.parse(Files.readAllBytes(file)).toString().contains("byteMin: ByteTag(42)"));
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void cutsAndPastesTagsKeepingTheirNames() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                int size = tree.getRoot().getChildren().size();
                tree.getSelectionModel().select(tree.getRoot());
                assertFalse(pane.canCutSelected());
                tree.getSelectionModel().select(child(tree.getRoot(), "byteMin"));
                copied(() -> {
                    pane.cutSelected();
                    assertEquals(size - 1, tree.getRoot().getChildren().size());
                    tree.getSelectionModel().select(tree.getRoot());
                    pane.paste();
                    assertEquals("byteMin", tree.getSelectionModel().getSelectedItem().getValue().label());
                    assertEquals(new ByteTag((byte) -128),
                        tree.getSelectionModel().getSelectedItem().getValue().tag());
                    assertEquals(size, tree.getRoot().getChildren().size());

                    tree.getSelectionModel().select(child(tree.getRoot(), "modifiedUtf8"));
                    int index = tree.getRoot().getChildren().indexOf(tree.getSelectionModel().getSelectedItem());
                    pane.paste();
                    TreeItem<NbtViewerPane.NbtNode> pasted = tree.getRoot().getChildren().get(index + 1);
                    assertSame(pasted, tree.getSelectionModel().getSelectedItem());
                    assertNotEquals("byteMin", pasted.getValue().label());
                    assertTrue(pasted.getValue().label().startsWith("byteMin"));
                });

                for (int change = 0; change < 3; change++) {
                    pane.undo();
                }

                assertFalse(pane.canUndo());
                assertEquals(size, tree.getRoot().getChildren().size());
                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void pastesTextFromElsewhereAndExplainsWhatCannotBePasted() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(tree.getRoot());
                copied(() -> {
                    Clipboard.getSystemClipboard().setContent(Map.of(DataFormat.PLAIN_TEXT, "{broken:"));
                    pane.paste();
                    layout(pane);
                    assertFalse(((Label) pane.lookup(".nbt-edit-error")).getText().isEmpty());
                    assertFalse(pane.canUndo());

                    Clipboard.getSystemClipboard().setContent(Map.of(DataFormat.PLAIN_TEXT, "{x:1}"));
                    pane.paste();
                    layout(pane);
                    assertEquals("", ((Label) pane.lookup(".nbt-edit-error")).getText());
                    editor(pane).setText("pasted");
                    press(editor(pane), KeyCode.ENTER);
                    assertEquals(SnbtParser.parse("{x:1}"), child(tree.getRoot(), "pasted").getValue().tag());
                });

                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void copiesAndPastesForTheTargetVersion() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                var version = new AtomicReference<>("1.20.1");
                pane.setTargetVersion(version::get);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(tree.getRoot());
                copied(() -> {
                    Clipboard clipboard = Clipboard.getSystemClipboard();
                    clipboard.setContent(Map.of(DataFormat.PLAIN_TEXT, "{x:[1,a]}"));
                    pane.paste();
                    layout(pane);
                    assertFalse(((Label) pane.lookup(".nbt-edit-error")).getText().isEmpty());
                    assertFalse(pane.canUndo());

                    version.set("1.21.5");
                    pane.paste();
                    layout(pane);
                    editor(pane).setText("mixed");
                    press(editor(pane), KeyCode.ENTER);
                    TreeItem<NbtViewerPane.NbtNode> mixed = child(tree.getRoot(), "mixed");
                    tree.getSelectionModel().select(mixed);
                    pane.copySelected(false);
                    assertEquals("{x:[1,\"a\"]}", clipboard.getString());

                    version.set("1.20.1");
                    pane.copySelected(false);
                    assertEquals("{x:[{\"\":1},{\"\":\"a\"}]}", clipboard.getString());
                    NbtTag tag = mixed.getValue().tag();
                    pane.cutSelected();
                    tree.getSelectionModel().select(tree.getRoot());
                    pane.paste();
                    assertEquals(tag, child(tree.getRoot(), "mixed").getValue().tag());
                });

                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void pastesLineBreaksThatTheClipboardReplaced() throws Exception {
        EditorOpenView view = open(Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt")));
        try {
            onFxThread(() -> {
                NbtViewerPane pane = show(view);
                pane.setTargetVersion(() -> "1.20.1");
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(tree.getRoot());
                copied(() -> {
                    Clipboard clipboard = Clipboard.getSystemClipboard();
                    clipboard.setContent(Map.of(DataFormat.PLAIN_TEXT, "{x:\"a\\nb\\\\\"}"));
                    pane.paste();
                    layout(pane);
                    editor(pane).setText("lines");
                    press(editor(pane), KeyCode.ENTER);
                    tree.getSelectionModel().select(child(tree.getRoot(), "lines"));
                    pane.cutSelected();
                    assertEquals("{x:\"a\nb\\\\\"}", clipboard.getString());

                    Map<DataFormat, Object> replaced = new HashMap<>();
                    clipboard.getContentTypes().forEach(type -> replaced.put(type, clipboard.getContent(type)));
                    replaced.put(DataFormat.PLAIN_TEXT, clipboard.getString().replace("\n", "\r\n"));
                    clipboard.setContent(replaced);
                    tree.getSelectionModel().select(tree.getRoot());
                    pane.paste();
                    assertEquals(new CompoundTag(Map.of("x", new StringTag("a\nb\\"))),
                        child(tree.getRoot(), "lines").getValue().tag());
                });

                return null;
            });
        } finally {
            close(view);
        }
    }

    @Test
    public void followsTheVersionOfTheProject() throws Exception {
        Files.writeString(tempDirectory.resolve("gradle.properties"), "minecraft_version=1.20.1");
        Path file = Files.write(tempDirectory.resolve("level.dat"), fixture("all_tags.nbt"));
        EditorOpenView view = open(file);
        try {
            await(() -> {
                NbtViewerPane pane = pane(view);
                TreeView<NbtViewerPane.NbtNode> tree = pane.treeView();
                tree.getSelectionModel().select(tree.getRoot());
                try {
                    copied(() -> {
                        Clipboard.getSystemClipboard().setContent(Map.of(DataFormat.PLAIN_TEXT, "[1,a]"));
                        pane.paste();
                    });
                } catch (ReflectiveOperationException exception) {
                    throw new AssertionError(exception);
                }

                if (!pane.canUndo())
                    return true;

                pane.undo();
                return false;
            });
        } finally {
            close(view);
        }
    }

    private static Stage ownedBy(Stage owner) {
        return Window.getWindows().stream().filter(Stage.class::isInstance).map(Stage.class::cast)
            .filter(stage -> stage.getOwner() == owner).findFirst().orElse(null);
    }

    private static NbtViewerPane show(EditorOpenView view) {
        NbtViewerPane pane = pane(view);
        new Scene(pane, 600, 2000);
        layout(pane);
        return pane;
    }

    private static void layout(NbtViewerPane pane) {
        pane.applyCss();
        pane.layout();
    }

    private static TextField editor(NbtViewerPane pane) {
        return assertInstanceOf(TextField.class, pane.lookup(".nbt-editor"));
    }

    private static MenuItem menuItem(TreeView<?> tree, int index) {
        ContextMenu menu = tree.getContextMenu();
        Event.fireEvent(menu, new WindowEvent(menu, WindowEvent.WINDOW_SHOWING));
        return menu.getItems().get(index);
    }

    private static void press(Node target, KeyCode code) {
        target.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    private static String listText(NbtTagType type, NbtTag... entries) {
        return assertInstanceOf(Label.class, new ListTag(type.getId(), List.of(entries)).render()).getText();
    }

    private static String copied(Runnable action) throws ReflectiveOperationException {
        // Use JavaFX's in-memory clipboard to keep tests isolated from the desktop clipboard.
        Field systemClipboard = Clipboard.class.getDeclaredField("systemClipboard");
        Method getLocalClipboard = Clipboard.class.getDeclaredMethod("getLocalClipboardImpl");
        systemClipboard.setAccessible(true);
        getLocalClipboard.setAccessible(true);
        Object original = systemClipboard.get(null);
        Clipboard clipboard = (Clipboard) getLocalClipboard.invoke(null);
        systemClipboard.set(null, clipboard);
        try {
            clipboard.setContent(Map.of(DataFormat.PLAIN_TEXT, NOTHING_COPIED));
            action.run();
            return clipboard.getString();
        } finally {
            systemClipboard.set(null, original);
            clipboard.clear();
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
            entries.put("entry" + index, new StringTag("value"));
        }

        return new CompoundTag(Map.of("", new CompoundTag(entries)));
    }

    private static EditorOpenView open(Path file) throws Exception {
        EditorOpenView view = onFxThread(
            () -> NbtLanguageSupport.INSTANCE.open(new RailroadProject(file.getParent(), "NBT",
                new WritableImage(1, 1)), DocumentId.create(), file));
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
            view.closeResources();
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
