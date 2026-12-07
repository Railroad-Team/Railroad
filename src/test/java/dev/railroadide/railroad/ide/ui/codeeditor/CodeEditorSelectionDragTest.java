package dev.railroadide.railroad.ide.ui.codeeditor;

import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.project.RailroadProject;
import javafx.application.Platform;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

import static dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport.onFx;
import static dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorRequestTestSupport.startFx;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class CodeEditorSelectionDragTest {
    private static final String SOURCE = "class A {\n    void run() {\n        call(value);\n    }\n}\n";

    @TempDir
    public Path directory;

    @BeforeAll
    public static void initializeFx() throws Exception {
        startFx();
        onFx(() -> {
            Platform.setImplicitExit(false);
            return null;
        });
    }

    @Test
    public void draggingSelectsTextWhenThePressMovesTheCaretAwayFromAHighlightedBracket() throws Exception {
        Path file = directory.resolve("A.java");
        Files.writeString(file, SOURCE);
        CodeEditorPane editor = onFx(() -> new CodeEditorPane(
            new RailroadProject(directory, "Selection drag", new WritableImage(1, 1)), DocumentId.create(), file,
            new CodeEditorConfig("java", null, null, null, null, null)));
        Stage stage = onFx(() -> {
            var window = new Stage();
            window.setScene(new Scene(new StackPane(editor), 600, 300));
            window.show();
            editor.requestFocus();
            // As after accepting a method completion, the caret sits beside highlighted parentheses.
            editor.moveTo(SOURCE.indexOf("(value)") + "(value)".length());
            editor.layout();
            return window;
        });

        try {
            int start = SOURCE.indexOf("value");
            int end = start + "value".length();
            onFx(() -> {
                Point2D from = characterEdge(editor, start, true);
                Point2D to = characterEdge(editor, end - 1, false);
                deliver(stage, MouseEvent.MOUSE_PRESSED, from, true);
                deliver(stage, MouseEvent.MOUSE_DRAGGED, from.midpoint(to), true);
                deliver(stage, MouseEvent.MOUSE_DRAGGED, to, true);
                deliver(stage, MouseEvent.MOUSE_RELEASED, to, false);
                return null;
            });

            assertEquals("value", onFx(editor::getSelectedText));
        } finally {
            onFx(() -> {
                stage.close();
                editor.discardChangesOnClose();
                editor.close();
                editor.dispose();
                return null;
            });
        }
    }

    private static Point2D characterEdge(CodeEditorPane editor, int index, boolean left) {
        Bounds bounds = editor.getCharacterBoundsOnScreen(index, index + 1).orElseThrow();
        return new Point2D(left ? bounds.getMinX() + 1 : bounds.getMaxX() - 1, bounds.getCenterY());
    }

    /**
     * Delivers the event the way the window does, so JavaFX tracks the pressed node across the gesture.
     */
    private static void deliver(Stage stage, EventType<MouseEvent> type, Point2D screen, boolean down)
        throws Exception {
        Scene scene = stage.getScene();
        double sceneX = screen.getX() - stage.getX() - scene.getX();
        double sceneY = screen.getY() - stage.getY() - scene.getY();
        var event = new MouseEvent(type, sceneX, sceneY, screen.getX(), screen.getY(), MouseButton.PRIMARY, 1,
            false, false, false, false, down, false, false, true, false, false, null);
        Method process = Scene.class.getDeclaredMethod("processMouseEvent", MouseEvent.class);
        process.setAccessible(true);
        process.invoke(scene, event);
    }
}
