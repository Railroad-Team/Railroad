package dev.railroadide.railroad.ide.ui.refactor;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.language.LanguageCapabilities;
import dev.railroadide.railroad.ide.language.LanguageSupportRegistry;
import dev.railroadide.railroad.ide.sst.document.api.DocumentUri;
import dev.railroadide.railroad.ide.sst.document.api.TextRange;
import dev.railroadide.railroad.ide.sst.edit.api.WorkspaceEditPreview;
import dev.railroadide.railroad.ide.ui.codeeditor.SyntaxHighlightingProvider;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.StyleSpan;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/**
 * Shows a {@link WorkspaceEditPreview} as a unified diff: a header per changed document or file operation, followed
 * by its changed lines with a few unchanged lines around them. Removed and added lines carry their line numbers before
 * and after the edit. Call on the JavaFX application thread.
 */
public final class WorkspaceEditPreviewView extends StackPane {
    private static final int CONTEXT_LINES = 2;
    private static final int MAX_HIGHLIGHTED_LENGTH = 500_000;

    private final CodeArea area = new CodeArea();
    private final Text measure = new Text();
    private Function<DocumentUri, @Nullable SyntaxHighlightingProvider> highlighting = _ -> null;
    private List<Row> rows = List.of();
    private int numberDigits = 1;

    /**
     * Creates an empty preview.
     */
    public WorkspaceEditPreviewView() {
        getStyleClass().add("workspace-edit-preview");
        area.getStyleClass().add("workspace-edit-preview-area");
        area.setEditable(false);
        area.setFocusTraversable(false);
        area.setParagraphGraphicFactory(this::gutter);
        getChildren().add(new VirtualizedScrollPane<>(area));
    }

    /**
     * Sets how the code in each changed document is syntax highlighted. Applies to previews shown afterwards.
     *
     * @param highlighting provider for a document's language, returning null to leave the document unhighlighted
     */
    public void setHighlighting(Function<DocumentUri, @Nullable SyntaxHighlightingProvider> highlighting) {
        this.highlighting = Objects.requireNonNull(highlighting, "highlighting");
    }

    /**
     * Highlights each document with the syntax highlighting of its language in a project.
     *
     * @param project project whose language sessions provide the highlighting
     * @return highlighting for {@link #setHighlighting}
     */
    public static Function<DocumentUri, @Nullable SyntaxHighlightingProvider> highlighting(Project project) {
        Objects.requireNonNull(project, "project");
        return uri -> uri.filePath().or(() -> uri.fileName().map(Path::of))
            .flatMap(LanguageSupportRegistry::find)
            .flatMap(support -> LanguageSupportRegistry.runtime().session(project, support.id(), "")
                .capability(LanguageCapabilities.HIGHLIGHTING))
            .orElse(null);
    }

    /**
     * Replaces the shown preview.
     *
     * @param preview preview computed by the workspace-edit service
     * @return number of text changes shown
     */
    public int show(WorkspaceEditPreview preview) {
        List<Row> shown = new ArrayList<>();
        int count = 0;
        for (WorkspaceEditPreview.DocumentPreview document : preview.documents()) {
            String detail = L18n.localize(document.changes().size() == 1
                ? "railroad.preview.change"
                : "railroad.preview.changes", document.changes().size())
                + " · " + L18n.localize("railroad.preview.target."
                    + document.target().name().toLowerCase(Locale.ROOT));
            shown.add(Row.file(fileName(document.uri()), detail));
            shown.addAll(new DocumentDiff(document, highlighter(document.uri())).rows());
            count += document.changes().size();
        }

        for (WorkspaceEditPreview.ResourcePreview resource : preview.resources()) {
            String text = switch (resource.kind()) {
                case RENAME -> L18n.localize("railroad.preview.rename_file", fileName(resource.source()),
                    fileName(resource.target()));
                case CREATE -> L18n.localize("railroad.preview.create_file", fileName(resource.target()));
                case DELETE -> L18n.localize("railroad.preview.delete_file", fileName(resource.source()));
            };

            shown.add(Row.file(text, ""));
        }

        display(shown);
        return count;
    }

    /**
     * Removes the shown preview.
     */
    public void clear() {
        display(List.of());
    }

    /**
     * Returns the shown lines. A changed file or file operation is followed by its indented lines, each starting with
     * {@code +} when added, {@code -} when removed, or a space when unchanged, then its line number and text. Gaps
     * between separate changes are shown as {@code ⋯}.
     *
     * @return preview lines in display order
     */
    public List<String> lines() {
        return rows.stream().map(row -> switch (row.kind()) {
            case FILE -> row.detail().isEmpty() ? row.text() : row.text() + " (" + row.detail() + ")";
            case GAP -> "  ⋯";
            case ADDED -> ("  + " + row.newLine() + " " + row.text()).stripTrailing();
            case REMOVED -> ("  - " + row.oldLine() + " " + row.text()).stripTrailing();
            case CONTEXT -> ("    " + row.newLine() + " " + row.text()).stripTrailing();
        }).toList();
    }

    @Override
    protected double computePrefHeight(double width) {
        Insets insets = getInsets();
        // One extra row leaves room for a horizontal scroll bar under long lines.
        return insets.getTop() + insets.getBottom() + (rows.size() + 1) * rowHeight();
    }

    @Override
    protected double computePrefWidth(double height) {
        int longest = 0;
        for (Row row : rows) {
            int length = row.kind() == Kind.FILE
                ? row.text().length() + row.detail().length() + 2
                : row.text().replace("\t", "    ").length() + numberDigits * 2 + 6;
            longest = Math.max(longest, length);
        }

        measure.setFont(codeFont());
        measure.setText("0".repeat(Math.max(1, longest)));
        Insets insets = getInsets();
        return insets.getLeft() + insets.getRight() + measure.getLayoutBounds().getWidth() + 24;
    }

    private double rowHeight() {
        measure.setFont(codeFont());
        measure.setText("Xg");
        return Math.ceil(measure.getLayoutBounds().getHeight()) + 2;
    }

    private static Font codeFont() {
        return Font.font("JetBrains Mono", Font.getDefault().getSize());
    }

    private @Nullable SyntaxHighlightingProvider highlighter(DocumentUri uri) {
        try {
            return highlighting.apply(uri);
        } catch (RuntimeException exception) {
            Railroad.LOGGER.warn("Failed to find syntax highlighting for {}", uri, exception);
            return null;
        }
    }

    private void display(List<Row> shown) {
        rows = List.copyOf(shown);
        numberDigits = Math.max(1, String.valueOf(rows.stream()
            .mapToInt(row -> Math.max(row.oldLine(), row.newLine()))
            .max().orElse(0)).length());
        var text = new StringBuilder();
        StyleSpansBuilder<Collection<String>> styles = new StyleSpansBuilder<>();
        for (int index = 0; index < rows.size(); index++) {
            Row row = rows.get(index);
            if (index > 0) {
                text.append('\n');
                styles.add(List.of(), 1);
            }

            if (row.kind() == Kind.FILE) {
                text.append(row.text());
                styles.add(List.of("workspace-edit-preview-file-name"), row.text().length());
                if (!row.detail().isEmpty()) {
                    text.append("  ").append(row.detail());
                    styles.add(List.of("workspace-edit-preview-file-detail"), row.detail().length() + 2);
                }
            } else {
                text.append(row.text());
                if (row.syntax() != null) {
                    for (StyleSpan<Collection<String>> span : row.syntax()) {
                        styles.add(span.getStyle(), span.getLength());
                    }
                } else {
                    styles.add(List.of(), row.text().length());
                }
            }
        }

        area.replaceText(text.toString());
        if (!text.isEmpty()) {
            area.setStyleSpans(0, styles.create());
        }

        for (int index = 0; index < rows.size(); index++) {
            area.setParagraphStyle(index, List.of(rows.get(index).kind().styleClass));
        }

        area.moveTo(0);
        area.showParagraphAtTop(0);
        requestLayout();
    }

    private Node gutter(int paragraph) {
        if (paragraph < 0 || paragraph >= rows.size() || rows.get(paragraph).kind() == Kind.FILE)
            return new Region();

        Row row = rows.get(paragraph);
        var oldNumber = new Label(number(row.oldLine()));
        var newNumber = new Label(number(row.newLine()));
        var sign = new Label(switch (row.kind()) {
            case ADDED -> "+";
            case REMOVED -> "−";
            case GAP -> "⋯";
            default -> " ";
        });

        oldNumber.getStyleClass().add("workspace-edit-preview-number");
        newNumber.getStyleClass().add("workspace-edit-preview-number");
        sign.getStyleClass().add("workspace-edit-preview-sign");
        var gutter = new HBox(6, oldNumber, newNumber, sign);
        gutter.setAlignment(Pos.CENTER_RIGHT);
        gutter.getStyleClass().addAll("workspace-edit-preview-gutter", row.kind().styleClass);
        return gutter;
    }

    private String number(int line) {
        String text = line > 0 ? String.valueOf(line) : "";
        return " ".repeat(numberDigits - text.length()) + text;
    }

    private static String fileName(@Nullable DocumentUri uri) {
        return uri == null ? "" : uri.fileName().orElse(uri.toString());
    }

    private enum Kind {
        FILE("workspace-edit-preview-file"),
        GAP("workspace-edit-preview-gap"),
        CONTEXT("workspace-edit-preview-context"),
        ADDED("workspace-edit-preview-added"),
        REMOVED("workspace-edit-preview-removed");

        private final String styleClass;

        Kind(String styleClass) {
            this.styleClass = styleClass;
        }
    }

    /**
     * One shown line.
     *
     * @param kind what the line shows
     * @param text file name or code
     * @param detail summary after a file name, otherwise empty
     * @param oldLine one-based line number before the edit, or 0
     * @param newLine one-based line number after the edit, or 0
     * @param syntax syntax styles of {@code text}, or null
     */
    private record Row(
        Kind kind,
        String text,
        String detail,
        int oldLine,
        int newLine,
        @Nullable StyleSpans<Collection<String>> syntax
    ) {
        private static Row file(String name, String detail) {
            return new Row(Kind.FILE, name, detail, 0, 0, null);
        }
    }

    /**
     * Groups one document's changes into hunks of changed lines surrounded by unchanged context.
     */
    private static final class DocumentDiff {
        private final WorkspaceEditPreview.DocumentPreview document;
        private final Side before;
        private final Side after;

        private DocumentDiff(
            WorkspaceEditPreview.DocumentPreview document,
            @Nullable SyntaxHighlightingProvider highlighter
        ) {
            this.document = document;
            this.before = new Side(document.before(), highlighter);
            this.after = new Side(document.after(), highlighter);
        }

        private List<Row> rows() {
            List<Block> blocks = blocks();
            List<Row> rows = new ArrayList<>();
            int index = 0;
            while (index < blocks.size()) {
                int last = index;
                while (last + 1 < blocks.size()
                    && blocks.get(last + 1).oldStart() - CONTEXT_LINES <= blocks.get(last).oldEnd() + CONTEXT_LINES) {
                    last++;
                }

                if (!rows.isEmpty()) {
                    rows.add(new Row(Kind.GAP, "", "", 0, 0, null));
                }

                Block first = blocks.get(index);
                int oldLine = Math.max(0, first.oldStart() - CONTEXT_LINES);
                int delta = first.newStart() - first.oldStart();
                for (int position = index; position <= last; position++) {
                    Block block = blocks.get(position);
                    for (; oldLine < block.oldStart(); oldLine++) {
                        rows.add(context(oldLine, oldLine + delta));
                    }

                    for (int line = block.oldStart(); line < block.oldEnd(); line++) {
                        rows.add(new Row(Kind.REMOVED, before.line(line), "", line + 1, 0, before.syntax(line)));
                    }

                    for (int line = block.newStart(); line < block.newEnd(); line++) {
                        rows.add(new Row(Kind.ADDED, after.line(line), "", 0, line + 1, after.syntax(line)));
                    }

                    oldLine = block.oldEnd();
                    delta = block.newEnd() - block.oldEnd();
                }

                int end = Math.min(before.visibleLines(), blocks.get(last).oldEnd() + CONTEXT_LINES);
                for (; oldLine < end && oldLine + delta < after.lineCount(); oldLine++) {
                    rows.add(context(oldLine, oldLine + delta));
                }

                index = last + 1;
            }

            return rows;
        }

        private Row context(int oldLine, int newLine) {
            return new Row(Kind.CONTEXT, after.line(newLine), "", oldLine + 1, newLine + 1, after.syntax(newLine));
        }

        /**
         * Maps each change to the lines it touches in both texts, merges changes sharing a line, and drops unchanged
         * lines from the ends of each block, so that inserted and removed lines are shown as such.
         */
        private List<Block> blocks() {
            List<Block> merged = new ArrayList<>();
            for (WorkspaceEditPreview.ChangePreview change : document.changes()) {
                TextRange replaced = change.before();
                TextRange inserted = change.after();
                var block = new Block(before.lineOf(replaced.start), before.lineOf(replaced.end) + 1,
                    after.lineOf(inserted.start), after.lineOf(inserted.end) + 1);
                if (!merged.isEmpty() && block.oldStart() < merged.getLast().oldEnd()) {
                    Block previous = merged.removeLast();
                    block = new Block(previous.oldStart(), Math.max(previous.oldEnd(), block.oldEnd()),
                        previous.newStart(), Math.max(previous.newEnd(), block.newEnd()));
                }

                merged.add(block);
            }

            List<Block> trimmed = new ArrayList<>();
            for (Block block : merged) {
                int oldStart = block.oldStart();
                int oldEnd = block.oldEnd();
                int newStart = block.newStart();
                int newEnd = block.newEnd();
                while (oldStart < oldEnd && newStart < newEnd && before.line(oldStart).equals(after.line(newStart))) {
                    oldStart++;
                    newStart++;
                }

                while (oldEnd > oldStart && newEnd > newStart
                    && before.line(oldEnd - 1).equals(after.line(newEnd - 1))) {
                    oldEnd--;
                    newEnd--;
                }

                if (oldStart < oldEnd || newStart < newEnd) {
                    trimmed.add(new Block(oldStart, oldEnd, newStart, newEnd));
                }
            }

            return trimmed;
        }
    }

    /**
     * Changed lines: {@code [oldStart, oldEnd)} before the edit are replaced by {@code [newStart, newEnd)} after it.
     */
    private record Block(int oldStart, int oldEnd, int newStart, int newEnd) {
    }

    /**
     * One text split into lines, with its syntax styles computed when first needed.
     */
    private static final class Side {
        private final String text;
        private final int[] starts;
        private final @Nullable SyntaxHighlightingProvider highlighter;
        private @Nullable StyleSpans<Collection<String>> styles;
        private boolean highlighted;

        private Side(String text, @Nullable SyntaxHighlightingProvider highlighter) {
            this.text = text;
            this.highlighter = highlighter;
            List<Integer> lineStarts = new ArrayList<>();
            lineStarts.add(0);
            for (int index = 0; index < text.length(); index++) {
                if (text.charAt(index) == '\n') {
                    lineStarts.add(index + 1);
                }
            }

            starts = lineStarts.stream().mapToInt(Integer::intValue).toArray();
        }

        private int lineCount() {
            return starts.length;
        }

        /**
         * Counts lines without the empty line after a final line break.
         */
        private int visibleLines() {
            return text.endsWith("\n") ? starts.length - 1 : starts.length;
        }

        private int lineOf(int offset) {
            int low = 0;
            int high = starts.length - 1;
            while (low < high) {
                int middle = (low + high + 1) >>> 1;
                if (starts[middle] <= offset) {
                    low = middle;
                } else {
                    high = middle - 1;
                }
            }

            return low;
        }

        private String line(int line) {
            int start = starts[line];
            int end = line + 1 < starts.length ? starts[line + 1] - 1 : text.length();
            if (end > start && text.charAt(end - 1) == '\r') {
                end--;
            }

            return text.substring(start, end);
        }

        private @Nullable StyleSpans<Collection<String>> syntax(int line) {
            if (!highlighted) {
                highlighted = true;
                if (highlighter != null && text.length() <= MAX_HIGHLIGHTED_LENGTH) {
                    try {
                        styles = highlighter.compute(text);
                    } catch (RuntimeException exception) {
                        Railroad.LOGGER.warn("Failed to highlight a workspace edit preview", exception);
                    }
                }
            }

            int start = starts[line];
            int length = line(line).length();
            if (styles == null || length == 0 || styles.length() < start + length)
                return null;

            return styles.subView(start, start + length);
        }
    }
}
