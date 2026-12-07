package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.diagnostics.SnbtDiagnosticsProvider;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceConfigurationSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.DefaultDocumentStore;
import dev.railroadide.railroad.ide.ui.SnbtEditorPane.LayoutType;
import dev.railroadide.railroad.ide.ui.SnbtEditorPane.VersionChoice;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorConfig;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorPane;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport;
import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtTargetVersion;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.DoubleTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.FacetDetectedEvent;
import dev.railroadide.railroad.project.RailroadProject;
import dev.railroadide.railroad.project.facet.Facet;
import dev.railroadide.railroad.project.facet.FacetManager;
import dev.railroadide.railroad.switchboard.pojo.MinecraftVersion;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport.onFx;
import static org.junit.jupiter.api.Assertions.*;

public class SnbtEditorPaneTest {
    private static final List<MinecraftVersion> VERSIONS = List.of(version("1.20.1", "release", 1),
        version("1.21.5", "release", 3), version("25w09a", "snapshot", 2));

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

    @Test
    public void showsTheProjectVersionAndRemembersAnotherForTheFile() throws Exception {
        Files.writeString(tempDirectory.resolve("gradle.properties"), "minecraft_version=1.20.1");
        open("{a: 1}");
        var ofProject = new VersionChoice("1.20.1", true);
        await(() -> ofProject.equals(pane.versionPicker().getValue()));
        Path file = editor.getFilePath();
        assertEquals("1.20.1", SnbtTargetVersion.find(project, file).orElseThrow());

        onFx(() -> {
            pane.versionPicker().getOnShowing().handle(null);
            return null;
        });

        var newer = new VersionChoice("1.21.5", false);
        await(() -> pane.versionPicker().getItems()
            .equals(List.of(ofProject, newer, new VersionChoice("1.20.1", false))));
        assertEquals(ofProject, pane.versionPicker().getValue());
        assertTrue(SnbtTargetVersion.selected(project, file).isEmpty(), "Loading must not select a version");

        onFx(() -> {
            pane.versionPicker().setValue(newer);
            return null;
        });

        assertEquals("1.21.5", SnbtTargetVersion.find(project, file).orElseThrow());
        Path other = Files.writeString(tempDirectory.resolve("other.snbt"), "{}");
        assertEquals("1.20.1", SnbtTargetVersion.find(project, other).orElseThrow());
        onFx(() -> {
            var reopened = new SnbtEditorPane(project, editor);
            assertEquals(newer, reopened.versionPicker().getValue());
            reopened.close();
            pane.versionPicker().setValue(ofProject);
            return null;
        });

        assertTrue(SnbtTargetVersion.selected(project, file).isEmpty());
    }

    @Test
    public void followsTheProjectVersionUntilClosed() throws Exception {
        open("{a: 1}");
        await(() -> pane.versionPicker().getValue().equals(new VersionChoice(null, true)));
        Files.writeString(tempDirectory.resolve("gradle.properties"), "minecraft_version=1.20.1");
        publishFacet();
        await(() -> new VersionChoice("1.20.1", true).equals(pane.versionPicker().getValue()));

        onFx(() -> {
            pane.close();
            return null;
        });

        Files.writeString(tempDirectory.resolve("gradle.properties"), "minecraft_version=1.21");
        publishFacet();
        Thread.sleep(300);
        assertEquals(new VersionChoice("1.20.1", true), onFx(() -> pane.versionPicker().getValue()));
    }

    @Test
    public void choosingAVersionUpdatesTheDiagnostics() throws Exception {
        List<String> checked = new CopyOnWriteArrayList<>();
        Path file = Files.writeString(tempDirectory.resolve("test.snbt"), "{a: 0xFF}");
        onFx(() -> {
            project = new RailroadProject(tempDirectory, "SNBT", new WritableImage(1, 1));
            var provider = new SnbtDiagnosticsProvider(path -> {
                Optional<String> version = SnbtTargetVersion.find(project, path);
                checked.add(version.orElse("unknown"));
                return version;
            });

            editor = new CodeEditorPane(project, DocumentId.create(), file,
                new CodeEditorConfig("snbt", null, provider, null, null, null));
            var store = new DefaultDocumentStore("test", new WorkspaceConfigurationSnapshot(0, Set.of()));
            store.publishBacking(editor.captureSnapshot());
            editor.setDocumentStore(store);
            pane = new SnbtEditorPane(project, editor, () -> CompletableFuture.completedFuture(VERSIONS));
            return null;
        });

        await(() -> checked.contains("unknown"));
        onFx(() -> {
            pane.versionPicker().setValue(new VersionChoice("1.20.1", false));
            return null;
        });

        await(() -> checked.getLast().equals("1.20.1"));
    }

    @Test
    public void theTreeReadsTheTextLikeTheVersion() throws Exception {
        Files.writeString(tempDirectory.resolve("gradle.properties"), "minecraft_version=1.20.1");
        open("{a: 2e3}");
        onFx(() -> {
            pane.applyLayout(LayoutType.SPLIT);
            return null;
        });

        awaitValue(new StringTag("2e3"));
        onFx(() -> {
            pane.versionPicker().setValue(new VersionChoice("1.21.5", false));
            return null;
        });

        awaitValue(new DoubleTag(2000));
        onFx(() -> {
            pane.versionPicker().setValue(new VersionChoice("1.20.1", true));
            return null;
        });

        awaitValue(new StringTag("2e3"));
    }

    private void awaitValue(NbtTag expected) throws Exception {
        await(() -> root() != null && root().getChildren().getFirst().getValue().tag().equals(expected));
    }

    @Test
    public void keepsTheChosenVersionWhenTheFileMoves() throws Exception {
        open("{a: 1}");
        Path file = editor.getFilePath();
        Path moved = tempDirectory.resolve("moved.snbt");
        onFx(() -> {
            pane.versionPicker().setValue(new VersionChoice("1.20.1", false));
            pane.rebind(moved);
            assertEquals(new VersionChoice("1.20.1", false), pane.versionPicker().getValue());
            return null;
        });

        assertEquals("1.20.1", SnbtTargetVersion.selected(project, moved).orElseThrow());
        assertTrue(SnbtTargetVersion.selected(project, file).isEmpty());
    }

    private void publishFacet() {
        Railroad.EVENT_BUS.publish(new FacetDetectedEvent(project, new Facet<>(FacetManager.GRADLE, null)));
    }

    private static MinecraftVersion version(String id, String type, int day) {
        LocalDateTime time = LocalDateTime.of(2025, 1, day, 0, 0);
        return new MinecraftVersion(id, type, "", time, time);
    }

    private void open(String text) throws Exception {
        Path file = Files.writeString(tempDirectory.resolve("test.snbt"), text);
        onFx(() -> {
            project = new RailroadProject(tempDirectory, "SNBT", new WritableImage(1, 1));
            editor = new TextEditorPane(DocumentId.create(), file, "snbt");
            pane = new SnbtEditorPane(project, editor, () -> CompletableFuture.completedFuture(VERSIONS));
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
        return (ToggleButton) ((Pane) ((Pane) pane.getTop()).getChildren().getLast()).getChildren()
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
