package dev.railroadide.railroad.ide.ui.codeeditor;

import dev.railroadide.railroad.command.CommandContext;
import dev.railroadide.railroad.command.CommandDispatcher;
import dev.railroadide.railroad.command.EditCommands;
import dev.railroadide.railroad.ide.WorkspaceModes;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.request.api.CancellationToken;
import dev.railroadide.railroad.ide.ui.JavaEditorFeatures;
import dev.railroadide.railroad.project.RailroadProject;
import dev.railroadide.railroad.settings.keybinds.Keybinds;
import javafx.application.Platform;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Line editing commands. In the texts, {@code |} marks the caret and {@code [} and {@code ]} the anchor and caret of a
 * selection.
 */
public class LineEditingTest {
    @TempDir
    public Path directory;

    @BeforeAll
    public static void startFx() throws Exception {
        WorkspaceModes.initialize();
        var started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyStarted) {
            Platform.runLater(started::countDown);
        }

        assertTrue(started.await(10, TimeUnit.SECONDS));
    }

    @Test
    public void togglesLineCommentsAtTheSmallestIndentation() throws Exception {
        assertEdit(LineEditing::toggleLineComment, "  int a;|\n", "  // int a;|\n");
        assertEdit(LineEditing::toggleLineComment, "  // int a;|\n", "  int a;|\n");
        assertEdit(LineEditing::toggleLineComment, "|a\n", "// |a\n");
        assertEdit(LineEditing::toggleLineComment,
            "[    a;\n\n  b;\n]c;\n",
            "[  //   a;\n\n  // b;\n]c;\n");
        assertEdit(LineEditing::toggleLineComment,
            "[  //   a;\n\n  // b;\n]c;\n",
            "[    a;\n\n  b;\n]c;\n");
        assertEdit(LineEditing::toggleLineComment, "[// a\nb]\n", "[// // a\n// b]\n");
        assertEdit(LineEditing::toggleLineComment, "  //x|\n", "  x|\n");
    }

    @Test
    public void togglesBlockComments() throws Exception {
        assertEdit(LineEditing::toggleBlockComment, "int [a + b];", "int [/*a + b*/];");
        assertEdit(LineEditing::toggleBlockComment, "int [/*a + b*/];", "int [a + b];");
        assertEdit(LineEditing::toggleBlockComment, "int [/* a */];", "int [a];");
        assertEdit(LineEditing::toggleBlockComment, "f(|);", "f(/*|*/);");
    }

    @Test
    public void duplicatesTheLineOrSelection() throws Exception {
        assertEdit(LineEditing::duplicate, "a\nb|c\nd", "a\nbc\nb|c\nd");
        assertEdit(LineEditing::duplicate, "last|", "last\nlast|");
        assertEdit(LineEditing::duplicate, "x[ab]y", "xab[ab]y");
    }

    @Test
    public void deletesTheSelectedLines() throws Exception {
        assertEdit(LineEditing::deleteLines, "one\ntw|o\nthree", "one\nth|ree");
        assertEdit(LineEditing::deleteLines, "one\ntwo|", "one|");
        assertEdit(LineEditing::deleteLines, "o[ne\ntwo\n]three", "|three");
        assertEdit(LineEditing::deleteLines, "only|", "|");
    }

    @Test
    public void movesTheSelectedLines() throws Exception {
        assertEdit(LineEditing::moveLinesUp, "a\nb|\nc", "b|\na\nc");
        assertEdit(LineEditing::moveLinesDown, "a\nb|\nc", "a\nc\nb|");
        assertEdit(LineEditing::moveLinesDown, "[a\nb]\nc\n", "c\n[a\nb]\n");
        assertEdit(LineEditing::moveLinesUp, "a|\nb", "a|\nb");
        assertEdit(LineEditing::moveLinesDown, "a\nb|", "a\nb|");
    }

    @Test
    public void joinsLinesWithoutTheirIndentation() throws Exception {
        assertEdit(LineEditing::joinLines, "foo(|\n    bar);", "foo(| bar);");
        assertEdit(LineEditing::joinLines, "[a  \n  b\n  c]\nd", "a b| c\nd");
        assertEdit(LineEditing::joinLines, "a|\n\nb", "a|\nb");
        assertEdit(LineEditing::joinLines, "last|", "last|");
    }

    @Test
    public void eachLineEditUndoesInOneStep() throws Exception {
        Path file = Files.writeString(directory.resolve("Example.java"), "a\nb\n");
        onFx(() -> {
            try (CodeEditorPane editor = open(file)) {
                editor.moveTo(2);
                LineEditing.moveLinesUp(editor);
                LineEditing.toggleLineComment(editor);
                assertEquals("// b\na\n", editor.getText());
                editor.undo();
                assertEquals("b\na\n", editor.getText());
                editor.undo();
                assertEquals("a\nb\n", editor.getText());
            }

            return null;
        });
    }

    @Test
    public void lineEditsRunFromTheirShortcuts() throws Exception {
        Path file = Files.writeString(directory.resolve("Example.java"), "a\nb");
        onFx(() -> {
            assertNotNull(Keybinds.DUPLICATE_LINES);
            try (CodeEditorPane editor = open(file)) {
                editor.moveTo(0);
                press(editor, KeyCode.D, true, false, false);
                assertEquals("a\na\nb", editor.getText());
                press(editor, KeyCode.DOWN, false, true, true);
                assertEquals("a\nb\na", editor.getText());
                press(editor, KeyCode.SLASH, true, false, false);
                assertEquals("a\nb\n// a", editor.getText());
                press(editor, KeyCode.K, true, true, false);
                assertEquals("a\nb", editor.getText());
            }

            return null;
        });
    }

    @Test
    public void commentCommandsAreUnavailableWithoutCommentSyntax() throws Exception {
        Path file = Files.writeString(directory.resolve("notes.txt"), "a");
        onFx(() -> {
            var project = new RailroadProject(directory, "Line editing", new WritableImage(1, 1));
            try (var editor = new CodeEditorPane(project, DocumentId.create(), file,
                new CodeEditorConfig("test", null, null, null, null, null))) {
                assertFalse(LineEditing.canToggleLineComment(editor));
                assertFalse(LineEditing.canToggleBlockComment(editor));
                LineEditing.toggleLineComment(editor);
                assertEquals("a", editor.getText());
            }

            return null;
        });
    }

    @Test
    public void editMenuCommandsActOnTheEditor() throws Exception {
        Path file = Files.writeString(directory.resolve("Example.java"), "hello world");
        onFx(() -> {
            try (CodeEditorPane editor = open(file)) {
                CommandContext<Void> context = CommandContext.forProject(null, editor);
                editor.selectRange(0, 5);
                assertTrue(CommandDispatcher.execute(EditCommands.COPY, context));
                assertEquals("hello", Clipboard.getSystemClipboard().getString());
                assertTrue(CommandDispatcher.execute(EditCommands.CUT, context));
                assertEquals(" world", editor.getText());
                editor.moveTo(editor.getLength());
                assertTrue(CommandDispatcher.execute(EditCommands.PASTE, context));
                assertEquals(" worldhello", editor.getText());
                assertTrue(CommandDispatcher.execute(EditCommands.UNDO, context));
                assertEquals(" world", editor.getText());
                assertTrue(CommandDispatcher.execute(EditCommands.REDO, context));
                assertEquals(" worldhello", editor.getText());
                editor.moveTo(0);
                assertFalse(EditCommands.COPY.canExecute(context), "Nothing is selected");
            }

            return null;
        });
    }

    private void assertEdit(Consumer<CodeEditorPane> edit, String before, String after) throws Exception {
        Path file = Files.writeString(directory.resolve("Example.java"), "");
        onFx(() -> {
            try (CodeEditorPane editor = open(file)) {
                place(editor, before);
                edit.accept(editor);
                assertEquals(after, marked(editor), before);
            }

            return null;
        });
    }

    private static void place(CodeEditorPane editor, String marked) {
        editor.replaceText(marked.replaceAll("[|\\[\\]]", ""));
        int caret = marked.indexOf('|');
        if (caret >= 0) {
            editor.moveTo(caret);
            return;
        }

        int anchor = marked.indexOf('[');
        int end = marked.indexOf(']') - 1;
        editor.selectRange(anchor, end);
    }

    private static String marked(CodeEditorPane editor) {
        var marked = new StringBuilder(editor.getText());
        if (editor.getSelection().getLength() == 0) {
            marked.insert(editor.getCaretPosition(), '|');
        } else {
            marked.insert(editor.getSelection().getEnd(), ']');
            marked.insert(editor.getSelection().getStart(), '[');
        }

        return marked.toString();
    }

    private CodeEditorPane open(Path file) {
        var project = new RailroadProject(directory, "Line editing", new WritableImage(1, 1));
        return new CodeEditorPane(project, DocumentId.create(), file,
            new CodeEditorConfig("test", null, null, null, null, null, null, null, new JavaEditorFeatures(),
                CancellationToken.none()));
    }

    private static void press(CodeEditorPane editor, KeyCode key, boolean shortcut, boolean shift, boolean alt) {
        editor.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, shift, shortcut, alt, false));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
