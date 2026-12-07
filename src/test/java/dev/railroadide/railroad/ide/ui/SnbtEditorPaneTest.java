package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.SnbtEditorPane.LayoutType;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport;
import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.RailroadProject;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeItem;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport.onFx;
import static org.junit.jupiter.api.Assertions.*;

public class SnbtEditorPaneTest {
    @TempDir
    public Path tempDirectory;

    private Project project;
    private TextEditorPane editor;
    private SnbtEditorPane pane;

    @BeforeAll
    public static void startJavaFx() throws Exception {
        CodeEditorRequestTestSupport.startFx();
    }

    @AfterEach
    public void closeEditor() throws Exception {
        onFx(() -> {
            editor.discardChangesOnClose();
            editor.close();
            pane.close();
            return null;
        });
    }

    @Test
    public void switchesBetweenTextSplitAndTree() throws Exception {
        open("{a: 1, b: 2}");
        onFx(() -> {
            assertShown(LayoutType.TEXT);
            for (LayoutType type : List.of(LayoutType.SPLIT, LayoutType.TREE, LayoutType.TEXT, LayoutType.TREE,
                LayoutType.SPLIT, LayoutType.TEXT)) {
                button(type).fire();
                assertShown(type);
                button(type).fire();
                assertShown(type);
            }

            return null;
        });
    }

    @Test
    public void remembersTheChosenLayoutForTheProject() throws Exception {
        open("{a: 1}");
        onFx(() -> {
            button(LayoutType.TREE).fire();
            var other = new TextEditorPane(DocumentId.create(), editor.getFilePath(), "snbt");
            var otherPane = new SnbtEditorPane(project, other);
            assertEquals(LayoutType.TREE, otherPane.layoutType());

            other.showSelection(0, 1);
            assertEquals(LayoutType.SPLIT, otherPane.layoutType());
            other.close();
            otherPane.close();

            assertEquals(LayoutType.TREE, new SnbtEditorPane(project, editor).layoutType(),
                "Navigation must not change the remembered layout");
            return null;
        });
    }

    @Test
    public void navigationBringsHiddenTextBack() throws Exception {
        open("{a: 1}");
        onFx(() -> {
            pane.applyLayout(LayoutType.TREE);
            editor.showSelection(1, 2);
            assertShown(LayoutType.SPLIT);

            pane.applyLayout(LayoutType.TREE);
            editor.textEditorAccess().reveal();
            assertShown(LayoutType.SPLIT);

            pane.applyLayout(LayoutType.TEXT);
            editor.showSelection(1, 2);
            assertShown(LayoutType.TEXT);
            return null;
        });
    }

    @Test
    public void focusesTheVisibleView() throws Exception {
        open("{a: 1}");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        awaitEntries("a");
        onFx(() -> {
            var scene = new Scene(pane);
            pane.requestFocus();
            assertSame(editor, scene.getFocusOwner());
            pane.applyLayout(LayoutType.TREE);
            pane.requestFocus();
            assertSame(pane.viewer().treeView(), scene.getFocusOwner());
            return null;
        });
    }

    @Test
    public void keepsTheRootWhenItHasASingleEntry() throws Exception {
        open("{only: {nested: 1}}");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        awaitEntries("only");
    }

    @Test
    public void showsRootsThatAreNotCompounds() throws Exception {
        open("[1, 2, 3]");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        await(() -> root() != null && root().getChildren().size() == 3);
    }

    @Test
    public void followsUnsavedEditsWhileOpen() throws Exception {
        open("{a: 1}");
        onFx(() -> {
            editor.replaceText("{a: 1, b: 2}");
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        awaitEntries("a", "b");
        onFx(() -> {
            editor.replaceText("{a: 1, b: 2, c: 3}");
            return null;
        });

        awaitEntries("a", "b", "c");
    }

    @Test
    public void catchesUpWithEditsMadeWhileClosed() throws Exception {
        open("{a: 1}");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            pane.applyLayout(LayoutType.TEXT);
            editor.replaceText("{b: 2}");
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        awaitEntries("b");
    }

    @Test
    public void keepsExpandedAndSelectedTagsAcrossInvalidText() throws Exception {
        open("{a: {x: 1}, b: 2}");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        awaitEntries("a", "b");
        onFx(() -> {
            TreeItem<NbtViewerPane.NbtNode> a = root().getChildren().getFirst();
            a.setExpanded(true);
            pane.viewer().treeView().getSelectionModel().select(a.getChildren().getFirst());
            assertTrue(pane.viewer().canCopySelected());
            editor.replaceText("{a: {x: 1}, b: }");
            return null;
        });

        await(() -> pane.viewer().getCenter() instanceof Label);
        onFx(() -> {
            assertFalse(pane.viewer().canCopySelected());
            editor.replaceText("{a: {x: 1}, b: 3}");
            return null;
        });

        await(() -> pane.viewer().getCenter() == pane.viewer().treeView());
        onFx(() -> {
            TreeItem<NbtViewerPane.NbtNode> a = root().getChildren().getFirst();
            assertTrue(a.isExpanded());
            assertSame(a.getChildren().getFirst(),
                pane.viewer().treeView().getSelectionModel().getSelectedItem());
            return null;
        });
    }

    @Test
    public void showsAMessageForBlankAndInvalidText() throws Exception {
        open(" \n");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            assertNull(pane.viewer().getCenter(), "Nothing is known about the text before it is parsed");
            return null;
        });

        awaitMessage("railroad.nbt.viewer.empty");
        onFx(() -> {
            editor.replaceText("{a: ");
            return null;
        });

        awaitMessage("railroad.nbt.viewer.invalid_snbt");
    }

    @Test
    public void stopsFollowingTheTextOnceClosed() throws Exception {
        open("{a: 1}");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        awaitEntries("a");
        onFx(() -> {
            editor.replaceText("{c: 3}");
            pane.close();
            pane.close();
            editor.replaceText("{b: 2}");
            return null;
        });

        Thread.sleep(500);
        onFx(() -> {
            assertEquals(List.of("a"), labels(root()));
            return null;
        });
    }

    private void open(String text) throws Exception {
        Path file = Files.writeString(tempDirectory.resolve("test.snbt"), text);
        onFx(() -> {
            project = new RailroadProject(tempDirectory, "SNBT", new WritableImage(1, 1));
            editor = new TextEditorPane(DocumentId.create(), file, "snbt");
            pane = new SnbtEditorPane(project, editor);
            return null;
        });
    }

    private void assertShown(LayoutType type) {
        assertEquals(type, pane.layoutType());
        List<Node> items = assertInstanceOf(SplitPane.class, pane.getCenter()).getItems();
        assertEquals(type == LayoutType.SPLIT ? 2 : 1, items.size());
        assertEquals(type != LayoutType.TEXT, items.contains(pane.viewer()));
        assertEquals(type == LayoutType.TREE, items.getFirst() == pane.viewer());
        for (LayoutType other : LayoutType.values()) {
            assertEquals(other == type, button(other).isSelected());
        }
    }

    private ToggleButton button(LayoutType type) {
        return (ToggleButton) ((Pane) ((Pane) pane.getTop()).getChildren().getFirst()).getChildren()
            .get(type.ordinal());
    }

    private TreeItem<NbtViewerPane.NbtNode> root() {
        return pane.viewer().treeView().getRoot();
    }

    private void awaitEntries(String... labels) throws Exception {
        await(() -> root() != null && labels(root()).equals(List.of(labels)));
    }

    private void awaitMessage(String key) throws Exception {
        await(() -> pane.viewer().getCenter() instanceof LocalizedLabel label && label.getKey().equals(key));
    }

    private static List<String> labels(TreeItem<NbtViewerPane.NbtNode> item) {
        return item.getChildren().stream().map(child -> child.getValue().label()).toList();
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        Callable<Boolean> check = condition::getAsBoolean;
        while (!onFx(check)) {
            assertTrue(System.nanoTime() < deadline, "Timed out");
            Thread.sleep(20);
        }
    }
}
