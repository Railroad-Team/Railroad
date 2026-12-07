package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.AppResources;
import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.MarkdownPreviewPane.MarkdownLayout;
import dev.railroadide.railroad.ide.ui.MarkdownPreviewPane.MarkdownLayoutType;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport;
import dev.railroadide.railroad.project.RailroadProject;
import dev.railroadide.railroad.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport.onFx;
import static org.junit.jupiter.api.Assertions.*;

public class MarkdownPreviewPaneTest {
    @TempDir
    public Path tempDirectory;

    private RailroadProject project;
    private MarkdownPreviewPane pane;

    @BeforeAll
    public static void startJavaFx() throws Exception {
        CodeEditorRequestTestSupport.startFx();
        Platform.setImplicitExit(false);
        Field hostServices = Railroad.class.getDeclaredField("hostServices");
        hostServices.setAccessible(true);
        onFx(() -> {
            if (hostServices.get(null) == null) {
                hostServices.set(null, new Railroad().getHostServices());
            }

            ThemeManager.init();
            if (ThemeManager.getTheme() == null) {
                ThemeManager.setTheme("");
            }

            return null;
        });
    }

    @BeforeEach
    public void open() throws Exception {
        Path file = Files.writeString(tempDirectory.resolve("README.md"), "text");
        onFx(() -> {
            project = new RailroadProject(tempDirectory, "Markdown", new WritableImage(1, 1));
            project.getDataStore().writeJson("markdown.json", new MarkdownLayout(MarkdownLayoutType.CODE));
            pane = new MarkdownPreviewPane(DocumentId.create(), file, project);
            return null;
        });
    }

    @AfterEach
    public void close() throws Exception {
        onFx(() -> {
            if (pane.getMarkdownEditorPane() != null) {
                pane.getMarkdownEditorPane().discardChangesOnClose();
            }

            pane.close();
            return null;
        });
    }

    @Test
    public void marksTheActiveLayout() throws Exception {
        onFx(() -> {
            assertSelected(MarkdownLayoutType.CODE);
            for (MarkdownLayoutType type : List.of(MarkdownLayoutType.SPLIT, MarkdownLayoutType.PREVIEW,
                MarkdownLayoutType.CODE)) {
                layoutButton(type).fire();
                assertSelected(type);
                layoutButton(type).fire();
                assertSelected(type);
            }

            pane.applyLayout(MarkdownLayoutType.PREVIEW);
            pane.textEditorAccess().reveal();
            assertSelected(MarkdownLayoutType.SPLIT);
            return null;
        });
    }

    @Test
    public void renderedPageFollowsTheThemeColors() throws Exception {
        onFx(() -> {
            pane.applyLayout(MarkdownLayoutType.PREVIEW);
            WebView page = pane.getChildren().stream().filter(WebView.class::isInstance).map(WebView.class::cast)
                .findFirst().orElseThrow();
            var scene = new Scene(pane);
            for (String background : List.of("#102030", "#f0f1f2")) {
                applyTheme(scene, background);
                assertEquals(Color.web(background), page.getPageFill());
                String stylesheet = page.getEngine().getUserStyleSheetLocation();
                var css = new String(Base64.getDecoder().decode(stylesheet.substring(stylesheet.indexOf(',') + 1)),
                    StandardCharsets.UTF_8);
                assertTrue(css.contains(background.equals("#102030")
                    ? "rgba(16, 32, 48, 1.0)"
                    : "rgba(240, 241, 242, 1.0)"), css);
                assertFalse(css.contains("%"), css);
            }

            return null;
        });
    }

    @Test
    public void insertsAnImageFromTheDialog() throws Exception {
        onFx(() -> {
            var stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(pane));
            stage.show();
            try {
                pane.getMarkdownEditorPane().selectAll();
                List<Window> before = List.copyOf(Window.getWindows());
                pane.imageDialog();
                Window dialog = Window.getWindows().stream().filter(window -> !before.contains(window)).findFirst()
                    .orElseThrow();
                Parent form = dialog.getScene().getRoot();
                List<TextField> fields = form.lookupAll(".text-field").stream().map(TextField.class::cast).toList();
                Button insert = form.lookupAll(".button").stream().map(Button.class::cast)
                    .filter(Button::isDefaultButton).findFirst().orElseThrow();
                assertEquals("text", fields.getFirst().getText());
                assertTrue(insert.isDisabled());

                fields.getLast().setText("images/logo.png");
                assertFalse(insert.isDisabled());
                insert.fire();
                assertFalse(dialog.isShowing());
                assertEquals("![text](images/logo.png)", pane.getMarkdownEditorPane().getText());
            } finally {
                stage.hide();
            }

            return null;
        });
    }

    private void assertSelected(MarkdownLayoutType expected) {
        for (MarkdownLayoutType type : MarkdownLayoutType.values()) {
            assertEquals(type == expected, layoutButton(type).isSelected(), type.name());
        }
    }

    private ToggleButton layoutButton(MarkdownLayoutType type) {
        String command = "railroad:markdown_layout_" + type.name().toLowerCase();
        return pane.lookupAll(".toggle-button").stream().map(ToggleButton.class::cast)
            .filter(button -> command.equals(button.getProperties().get("railroad:command-id"))).findFirst()
            .orElseThrow();
    }

    private static void applyTheme(Scene scene, String background) {
        String theme = """
            .root {
                -color-bg-default: %s;
                -color-fg-default: #777777;
                -color-accent-fg: #0000ff;
                -color-border-default: #888888;
                -color-neutral-subtle: #999999;
            }
            """.formatted(background);
        scene.getStylesheets().setAll(
            "data:text/css;base64," + Base64.getEncoder().encodeToString(theme.getBytes(StandardCharsets.UTF_8)),
            AppResources.getResource("styles/components/markdown-preview.css").toExternalForm());
        scene.getRoot().applyCss();
    }
}
