package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport;
import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.ui.localized.LocalizedLabel;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TreeItem;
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
    public void opensAndClosesTheTreeBesideTheText() throws Exception {
        open("{a: 1, b: 2}");
        onFx(() -> {
            assertEquals(1, split().getItems().size());
            pane.treeVisibleProperty().set(true);
            assertEquals(2, split().getItems().size());
            assertSame(pane.viewer(), split().getItems().getLast());
            return null;
        });

        awaitEntries("a", "b");
        onFx(() -> {
            pane.treeVisibleProperty().set(false);
            assertEquals(1, split().getItems().size());
            assertNotSame(pane.viewer(), split().getItems().getFirst());
            return null;
        });
    }

    @Test
    public void keepsTheRootWhenItHasASingleEntry() throws Exception {
        open("{only: {nested: 1}}");
        onFx(() -> {
            pane.treeVisibleProperty().set(true);
            return null;
        });

        awaitEntries("only");
    }

    @Test
    public void showsRootsThatAreNotCompounds() throws Exception {
        open("[1, 2, 3]");
        onFx(() -> {
            pane.treeVisibleProperty().set(true);
            return null;
        });

        await(() -> root() != null && root().getChildren().size() == 3);
    }

    @Test
    public void followsUnsavedEditsWhileOpen() throws Exception {
        open("{a: 1}");
        onFx(() -> {
            editor.replaceText("{a: 1, b: 2}");
            pane.treeVisibleProperty().set(true);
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
            pane.treeVisibleProperty().set(true);
            pane.treeVisibleProperty().set(false);
            editor.replaceText("{b: 2}");
            pane.treeVisibleProperty().set(true);
            return null;
        });

        awaitEntries("b");
    }

    @Test
    public void keepsExpandedAndSelectedTagsAcrossInvalidText() throws Exception {
        open("{a: {x: 1}, b: 2}");
        onFx(() -> {
            pane.treeVisibleProperty().set(true);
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
            pane.treeVisibleProperty().set(true);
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
            pane.treeVisibleProperty().set(true);
            return null;
        });

        awaitEntries("a");
        onFx(() -> {
            editor.replaceText("{c: 3}");
            pane.close();
            pane.close();
            assertFalse(pane.treeVisibleProperty().get());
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
            editor = new TextEditorPane(DocumentId.create(), file, "snbt");
            pane = new SnbtEditorPane(editor);
            return null;
        });
    }

    private SplitPane split() {
        return assertInstanceOf(SplitPane.class, pane.getCenter());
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
