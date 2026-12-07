package dev.railroadide.railroad.ide.ui.codeeditor;

import javafx.scene.control.IndexRange;
import org.fxmisc.richtext.model.TwoDimensional.Bias;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Editing commands that act on whole lines of a code editor: comments, duplication, deletion, moving and joining.
 * Each command is one undoable change and keeps the selection on the text it was made on. A selection ending at the
 * start of a line does not include that line. Call on the JavaFX application thread.
 */
public final class LineEditing {
    private LineEditing() {
    }

    /**
     * Reports whether the editor's language has line comments, so that {@link #toggleLineComment} can act.
     *
     * @param editor editor to check
     * @return whether line comments can be toggled
     */
    public static boolean canToggleLineComment(CodeEditorPane editor) {
        return editor.isEditable() && editor.editorFeatures().lineComment() != null;
    }

    /**
     * Reports whether the editor's language has block comments, so that {@link #toggleBlockComment} can act.
     *
     * @param editor editor to check
     * @return whether block comments can be toggled
     */
    public static boolean canToggleBlockComment(CodeEditorPane editor) {
        return editor.isEditable() && editor.editorFeatures().blockComment() != null;
    }

    /**
     * Comments out the selected lines, or uncomments them when every non-blank one is already commented. Comment
     * markers are inserted at the smallest indentation of the lines, followed by a space.
     *
     * @param editor editor to change
     */
    public static void toggleLineComment(CodeEditorPane editor) {
        String marker = editor.editorFeatures().lineComment();
        if (!editor.isEditable() || marker == null)
            return;

        Lines lines = selectedLines(editor);
        List<String> texts = new ArrayList<>();
        for (int line = lines.first(); line <= lines.last(); line++) {
            texts.add(editor.getParagraph(line).getText());
        }

        boolean allBlank = texts.stream().allMatch(String::isBlank);
        boolean uncomment = !allBlank && texts.stream()
            .filter(text -> !text.isBlank())
            .allMatch(text -> text.stripLeading().startsWith(marker));
        int column = texts.stream()
            .filter(text -> allBlank || !text.isBlank())
            .mapToInt(LineEditing::indentation)
            .min().orElse(0);
        List<LineEdit> edits = new ArrayList<>();
        for (String text : texts) {
            if (!allBlank && text.isBlank()) {
                edits.add(null);
            } else if (uncomment) {
                int start = indentation(text);
                int removed = marker.length();
                if (text.startsWith(" ", start + removed)) {
                    removed++;
                }

                edits.add(new LineEdit(start, removed, ""));
            } else {
                edits.add(new LineEdit(column, 0, marker + " "));
            }
        }

        applyLineEdits(editor, lines, texts, edits);
    }

    /**
     * Encloses the selection in a block comment, or removes the markers when the selection is a block comment.
     * Without a selection, inserts empty markers with the caret between them.
     *
     * @param editor editor to change
     */
    public static void toggleBlockComment(CodeEditorPane editor) {
        EditorFeatures.BlockComment markers = editor.editorFeatures().blockComment();
        if (!editor.isEditable() || markers == null)
            return;

        IndexRange selection = editor.getSelection();
        String selected = editor.getSelectedText();
        String stripped = selected.strip();
        if (stripped.length() >= markers.start().length() + markers.end().length()
            && stripped.startsWith(markers.start()) && stripped.endsWith(markers.end())) {
            int start = selection.getStart() + selected.indexOf(markers.start());
            int end = selection.getStart() + selected.lastIndexOf(markers.end()) + markers.end().length();
            String inner = stripped.substring(markers.start().length(), stripped.length() - markers.end().length());
            if (inner.length() >= 2 && inner.startsWith(" ") && inner.endsWith(" ")) {
                inner = inner.substring(1, inner.length() - 1);
            }

            replace(editor, start, end, inner, start, start + inner.length());
            return;
        }

        String text = markers.start() + selected + markers.end();
        int innerStart = selection.getStart() + markers.start().length();
        if (selected.isEmpty()) {
            replace(editor, selection.getStart(), selection.getEnd(), text, innerStart, innerStart);
        } else {
            replace(editor, selection.getStart(), selection.getEnd(), text, selection.getStart(),
                selection.getStart() + text.length());
        }
    }

    /**
     * Duplicates the selection after itself and selects the copy, or without a selection duplicates the caret's line
     * below it and moves the caret onto the copy.
     *
     * @param editor editor to change
     */
    public static void duplicate(CodeEditorPane editor) {
        if (!editor.isEditable())
            return;

        IndexRange selection = editor.getSelection();
        int anchor = editor.getAnchor();
        int caret = editor.getCaretPosition();
        if (selection.getLength() > 0) {
            String text = editor.getSelectedText();
            replace(editor, selection.getEnd(), selection.getEnd(), text, anchor + text.length(),
                caret + text.length());
            return;
        }

        Lines lines = selectedLines(editor);
        int start = lineStart(editor, lines.first());
        int end = lineEnd(editor, lines.last());
        String block = editor.getText(start, end);
        int shift = block.length() + 1;
        replace(editor, end, end, "\n" + block, anchor + shift, caret + shift);
    }

    /**
     * Deletes the selected lines, including their line break, leaving the caret in its column on the following line.
     *
     * @param editor editor to change
     */
    public static void deleteLines(CodeEditorPane editor) {
        if (!editor.isEditable())
            return;

        Lines lines = selectedLines(editor);
        int column = editor.getCaretColumn();
        int lineCount = editor.getParagraphs().size();
        int start = lineStart(editor, lines.first());
        int end = lineEnd(editor, lines.last());
        if (lines.last() + 1 < lineCount) {
            end = lineStart(editor, lines.last() + 1);
        } else if (lines.first() > 0) {
            start = lineEnd(editor, lines.first() - 1);
        }

        editor.getUndoManager().preventMerge();
        editor.replaceText(start, end, "");
        editor.getUndoManager().preventMerge();
        int line = Math.min(lines.first(), editor.getParagraphs().size() - 1);
        editor.moveTo(line, Math.min(column, editor.getParagraphLength(line)));
        editor.requestFollowCaret();
    }

    /**
     * Swaps the selected lines with the line above them.
     *
     * @param editor editor to change
     */
    public static void moveLinesUp(CodeEditorPane editor) {
        moveLines(editor, true);
    }

    /**
     * Swaps the selected lines with the line below them.
     *
     * @param editor editor to change
     */
    public static void moveLinesDown(CodeEditorPane editor) {
        moveLines(editor, false);
    }

    /**
     * Joins the selected lines, or the caret's line and the next one, into one line. Each joined line loses its
     * indentation and is separated from the previous text by a single space.
     *
     * @param editor editor to change
     */
    public static void joinLines(CodeEditorPane editor) {
        if (!editor.isEditable())
            return;

        Lines lines = selectedLines(editor);
        int last = lines.last() > lines.first() ? lines.last() : lines.first() + 1;
        if (last >= editor.getParagraphs().size())
            return;

        var joined = new StringBuilder(editor.getParagraph(lines.first()).getText());
        int seam = joined.length();
        for (int line = lines.first() + 1; line <= last; line++) {
            String previous = joined.toString().stripTrailing();
            String next = editor.getParagraph(line).getText().stripLeading();
            joined.setLength(previous.length());
            seam = previous.length();
            if (!previous.isEmpty() && !next.isEmpty()) {
                joined.append(' ');
            }

            joined.append(next);
        }

        int start = lineStart(editor, lines.first());
        replace(editor, start, lineEnd(editor, last), joined.toString(), start + seam, start + seam);
    }

    private static void moveLines(CodeEditorPane editor, boolean up) {
        if (!editor.isEditable())
            return;

        Lines lines = selectedLines(editor);
        int neighbour = up ? lines.first() - 1 : lines.last() + 1;
        if (neighbour < 0 || neighbour >= editor.getParagraphs().size())
            return;

        String block = editor.getText(lineStart(editor, lines.first()), lineEnd(editor, lines.last()));
        String other = editor.getParagraph(neighbour).getText();
        int start = lineStart(editor, up ? neighbour : lines.first());
        int end = lineEnd(editor, up ? lines.last() : neighbour);
        int shift = (up ? -1 : 1) * (other.length() + 1);
        replace(editor, start, end, up ? block + "\n" + other : other + "\n" + block, editor.getAnchor() + shift,
            editor.getCaretPosition() + shift);
    }

    /**
     * Replaces the given lines with their edited versions in one change, mapping the selection through the edits.
     */
    private static void applyLineEdits(
        CodeEditorPane editor,
        Lines lines,
        List<String> texts,
        List<@Nullable LineEdit> edits
    ) {
        int regionStart = lineStart(editor, lines.first());
        var replacement = new StringBuilder();
        int[] newStarts = new int[texts.size()];
        for (int index = 0; index < texts.size(); index++) {
            if (index > 0) {
                replacement.append('\n');
            }

            newStarts[index] = regionStart + replacement.length();
            String text = texts.get(index);
            LineEdit edit = edits.get(index);
            replacement.append(edit == null
                ? text
                : text.substring(0, edit.column()) + edit.inserted() + text.substring(edit.column() + edit.removed()));
        }

        int regionEnd = lineEnd(editor, lines.last());
        int delta = regionStart + replacement.length() - regionEnd;
        int anchorOffset = editor.getAnchor();
        int caretOffset = editor.getCaretPosition();
        // A selection starting where a marker is inserted grows to include it; a caret moves past it.
        int anchor = mapOffset(editor, anchorOffset, anchorOffset < caretOffset, lines, edits, newStarts, regionEnd,
            delta);
        int caret = mapOffset(editor, caretOffset, caretOffset < anchorOffset, lines, edits, newStarts, regionEnd,
            delta);
        replace(editor, regionStart, regionEnd, replacement.toString(), anchor, caret);
    }

    private static int mapOffset(
        CodeEditorPane editor,
        int offset,
        boolean selectionStart,
        Lines lines,
        List<@Nullable LineEdit> edits,
        int[] newStarts,
        int regionEnd,
        int delta
    ) {
        int line = lineOf(editor, offset);
        if (line < lines.first())
            return offset;

        if (line > lines.last())
            return offset + delta;

        int column = offset - lineStart(editor, line);
        LineEdit edit = edits.get(line - lines.first());
        if (edit != null && column >= edit.column() && !(selectionStart && column == edit.column())) {
            column = column >= edit.column() + edit.removed()
                ? column - edit.removed() + edit.inserted().length()
                : edit.column();
        }

        return Math.min(newStarts[line - lines.first()] + column, regionEnd + delta);
    }

    private static void replace(CodeEditorPane editor, int start, int end, String text, int anchor, int caret) {
        editor.getUndoManager().preventMerge();
        editor.replaceText(start, end, text);
        editor.getUndoManager().preventMerge();
        editor.selectRange(anchor, caret);
        editor.requestFollowCaret();
    }

    private static Lines selectedLines(CodeEditorPane editor) {
        IndexRange selection = editor.getSelection();
        int first = lineOf(editor, selection.getStart());
        int last = lineOf(editor, selection.getEnd());
        if (last > first && lineStart(editor, last) == selection.getEnd()) {
            last--;
        }

        return new Lines(first, last);
    }

    private static int lineOf(CodeEditorPane editor, int offset) {
        return editor.offsetToPosition(offset, Bias.Forward).getMajor();
    }

    private static int lineStart(CodeEditorPane editor, int line) {
        return editor.getAbsolutePosition(line, 0);
    }

    private static int lineEnd(CodeEditorPane editor, int line) {
        return lineStart(editor, line) + editor.getParagraphLength(line);
    }

    private static int indentation(String text) {
        int index = 0;
        while (index < text.length() && (text.charAt(index) == ' ' || text.charAt(index) == '\t')) {
            index++;
        }

        return index;
    }

    /**
     * Lines {@code first} to {@code last}, inclusive.
     */
    private record Lines(int first, int last) {
    }

    /**
     * Replaces {@code removed} characters at {@code column} of a line with {@code inserted}.
     */
    private record LineEdit(int column, int removed, String inserted) {
    }
}
