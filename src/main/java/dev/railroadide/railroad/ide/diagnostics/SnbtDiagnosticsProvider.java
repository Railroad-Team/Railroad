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
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtSyntax;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Reports the first SNBT syntax error in a document, and syntax that the Minecraft version it is written for cannot
 * read.
 */
public final class SnbtDiagnosticsProvider implements DiagnosticsProvider<TextEditorDiagnostic> {
    /**
     * Code of an SNBT syntax error.
     */
    public static final String SYNTAX_ERROR = "SNBT_SYNTAX_ERROR";
    /**
     * Code of valid SNBT syntax that the target version cannot read.
     */
    public static final String UNSUPPORTED_SYNTAX = "SNBT_UNSUPPORTED_SYNTAX";
    private static final String SOURCE = "railroad:snbt";

    private final Function<Path, Optional<String>> targetVersion;

    /**
     * Creates a provider that checks syntax against a target version.
     *
     * @param targetVersion finds the ID of the Minecraft version a file is written for, or empty to accept any syntax.
     *            It is called on a background thread, and only for files with version-dependent syntax.
     */
    public SnbtDiagnosticsProvider(Function<Path, Optional<String>> targetVersion) {
        this.targetVersion = Objects.requireNonNull(targetVersion, "targetVersion");
    }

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
        List<SnbtSyntax.Use> uses = new ArrayList<>();
        List<TextEditorDiagnostic> diagnostics = new ArrayList<>();
        try {
            SnbtParser.parse(text, uses::add);
        } catch (SnbtParseException exception) {
            int[] range = range(text, exception.offset());
            diagnostics.add(error(snapshot, range[0], range[1], SYNTAX_ERROR, exception.reason()));
        } catch (NbtParseException exception) {
            int[] range = range(text, 0);
            diagnostics.add(error(snapshot, range[0], range[1], SYNTAX_ERROR, exception.getMessage()));
        }

        if (!uses.isEmpty()) {
            snapshot.uri().filePath().flatMap(targetVersion).ifPresent(version -> uses.stream()
                .filter(use -> !use.syntax().isReadableBy(version))
                .map(use -> error(snapshot, use.start(), use.end(), UNSUPPORTED_SYNTAX,
                    use.describeProblem(version)))
                .forEach(diagnostics::add));
        }

        return new FeatureResult<>(context, DiagnosticsProvider.validated(diagnostics, context));
    }

    private static TextEditorDiagnostic error(
        TextDocumentSnapshot snapshot,
        int start,
        int end,
        String code,
        String message
    ) {
        return new TextEditorDiagnostic(Location.TextLocation.from(snapshot, start, end), DiagnosticSeverity.ERROR,
            code, message, SOURCE, DiagnosticOrigin.SYNTAX, Set.of(), List.of(), null);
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
