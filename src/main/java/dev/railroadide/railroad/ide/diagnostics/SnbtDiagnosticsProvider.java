package dev.railroadide.railroad.ide.diagnostics;

import dev.railroadide.railroad.ide.diagnostics.EditorDiagnostic.TextEditorDiagnostic;
import dev.railroadide.railroad.ide.sst.document.api.DocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.Location;
import dev.railroadide.railroad.ide.sst.document.api.TextDocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceConfigurationSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceSnapshot;
import dev.railroadide.railroad.ide.sst.request.api.CancellationToken;
import dev.railroadide.railroad.ide.sst.request.api.Deadline;
import dev.railroadide.railroad.ide.sst.request.api.FeatureRequestContext;
import dev.railroadide.railroad.ide.sst.request.api.FeatureResult;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParseException;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reports the first SNBT syntax error in a document, underlining the token where parsing failed.
 */
public final class SnbtDiagnosticsProvider implements DiagnosticsProvider<TextEditorDiagnostic> {
    /**
     * Code of an SNBT syntax error.
     */
    public static final String SYNTAX_ERROR = "SNBT_SYNTAX_ERROR";
    private static final String SOURCE = "railroad:snbt";

    @Override
    public @NotNull List<TextEditorDiagnostic> compute(DocumentSnapshot snapshot) {
        var workspace = new WorkspaceSnapshot("snbt", Map.of(snapshot.id(), snapshot),
            new WorkspaceConfigurationSnapshot(0, Set.of()), 0);
        return compute(new FeatureRequestContext(workspace, snapshot, CancellationToken.none(), Deadline.none()))
            .value();
    }

    @Override
    public @NotNull FeatureResult<List<TextEditorDiagnostic>> compute(FeatureRequestContext context) {
        context.checkActive();
        if (!(context.documentSnapshot() instanceof TextDocumentSnapshot snapshot) || snapshot.text().isBlank())
            return new FeatureResult<>(context, List.of());

        String text = snapshot.text();
        String message;
        int offset;
        try {
            SnbtParser.parse(text);
            return new FeatureResult<>(context, List.of());
        } catch (SnbtParseException exception) {
            message = exception.reason();
            offset = exception.offset();
        } catch (NbtParseException exception) {
            message = exception.getMessage();
            offset = 0;
        }

        int[] range = range(text, offset);
        var diagnostic = new TextEditorDiagnostic(Location.TextLocation.from(snapshot, range[0], range[1]),
            DiagnosticSeverity.ERROR, SYNTAX_ERROR, message, SOURCE, DiagnosticOrigin.SYNTAX, Set.of(), List.of(),
            null);
        return new FeatureResult<>(context, DiagnosticsProvider.validated(List.of(diagnostic), context));
    }

    /**
     * Extends the error offset over the bare token or quoted string that starts there. An error at the end of input
     * marks the last visible character instead, so the diagnostic is never an invisible empty range.
     */
    private static int[] range(String text, int offset) {
        if (offset >= text.length()) {
            int end = text.length();
            while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
                end--;
            }

            return new int[]{Math.max(0, end - 1), end};
        }

        char first = text.charAt(offset);
        int end = offset + 1;
        if (SnbtParser.isBareCharacter(first)) {
            while (end < text.length() && SnbtParser.isBareCharacter(text.charAt(end))) {
                end++;
            }
        } else if (first == '"' || first == '\'') {
            while (end < text.length() && text.charAt(end) != '\n') {
                char current = text.charAt(end++);
                if (current == first)
                    break;

                if (current == '\\' && end < text.length()) {
                    end++;
                }
            }
        }

        return new int[]{offset, end};
    }
}
