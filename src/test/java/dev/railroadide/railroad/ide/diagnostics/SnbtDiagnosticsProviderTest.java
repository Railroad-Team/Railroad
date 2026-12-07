package dev.railroadide.railroad.ide.diagnostics;

import dev.railroadide.railroad.ide.diagnostics.EditorDiagnostic.TextEditorDiagnostic;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.document.api.DocumentOrigin;
import dev.railroadide.railroad.ide.sst.document.api.DocumentUri;
import dev.railroadide.railroad.ide.sst.document.api.DocumentVersion;
import dev.railroadide.railroad.ide.sst.document.api.TextDocumentSnapshot;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.localization.Languages;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

public class SnbtDiagnosticsProviderTest {
    @TempDir
    public Path directory;
    private final List<Path> requestedFiles = new ArrayList<>();
    private String version;
    private final SnbtDiagnosticsProvider provider = new SnbtDiagnosticsProvider(file -> {
        requestedFiles.add(file);
        return Optional.ofNullable(version);
    });

    @BeforeAll
    public static void loadLanguage() {
        L18n.loadLanguage(Languages.EN_US);
    }

    @Test
    public void reportsNothingForValidSnbt() {
        assertEquals(List.of(), diagnose("{a: 1b, list: [1, 2], array: [I; 3], text: \"hello\"}"));
    }

    @Test
    public void reportsNothingForABlankDocument() {
        assertEquals(List.of(), diagnose(""));
        assertEquals(List.of(), diagnose("  \n\t\n"));
    }

    @Test
    public void reportsASyntaxErrorWithoutRepeatingItsPosition() {
        TextEditorDiagnostic diagnostic = single("{\n  a: 1,\n  a: 2\n}");

        assertEquals(SnbtDiagnosticsProvider.SYNTAX_ERROR, diagnostic.code());
        assertEquals(DiagnosticSeverity.ERROR, diagnostic.kind());
        assertEquals(DiagnosticOrigin.SYNTAX, diagnostic.origin());
        assertTrue(diagnostic.message().contains("Duplicate key 'a'"), diagnostic.message());
        assertFalse(diagnostic.message().contains("line"), diagnostic.message());
    }

    @Test
    public void underlinesTheBareTokenWhereParsingFailed() {
        String text = "{\n  a: 1,\n  a: 2\n}";
        assertEquals("a", underlined(text, single(text)));
        assertEquals(text.lastIndexOf('a'), single(text).location().range().start);

        String array = "[B; 1b, 222, 3b]";
        assertEquals("222", underlined(array, single(array)));
    }

    @Test
    public void underlinesTheQuotedStringWhereParsingFailed() {
        String text = "[I; 1, \"two \\\" three\", 4]";
        assertEquals("\"two \\\" three\"", underlined(text, single(text)));
    }

    @Test
    public void underlinesAnUnterminatedStringToTheEndOfItsLine() {
        String text = "{\n  a: \"abc\n}";
        assertEquals("\"abc", underlined(text, single(text)));
    }

    @Test
    public void underlinesASingleUnexpectedCharacter() {
        String text = "{a: 1; b: 2}";
        assertEquals(";", underlined(text, single(text)));
    }

    @Test
    public void underlinesTheLastVisibleCharacterForErrorsAtTheEnd() {
        String text = "{a: 1\n\n";
        assertEquals("1", underlined(text, single(text)));
    }

    @Test
    public void underlinesSyntaxThatIsTooNewForTheVersion() {
        version = "1.20.1";
        String text = "{a: 0xFF, b: 1, c: \"x\\ny\"}";
        List<TextEditorDiagnostic> diagnostics = diagnose(text);
        assertEquals(List.of("0xFF", "\\n"),
            diagnostics.stream().map(diagnostic -> underlined(text, diagnostic)).toList());
        assertEquals(SnbtDiagnosticsProvider.UNSUPPORTED_SYNTAX, diagnostics.getFirst().code());
        assertEquals(DiagnosticSeverity.ERROR, diagnostics.getFirst().kind());
        assertEquals("Minecraft 1.20.1 reads this as text. Hexadecimal numbers need Minecraft 1.21.5 or newer.",
            diagnostics.getFirst().message());
        assertEquals(List.of(directory.resolve("data.snbt")), requestedFiles);

        version = "1.21.5";
        assertEquals(List.of(), diagnose(text));
        version = null;
        assertEquals(List.of(), diagnose(text));
    }

    @Test
    public void underlinesSyntaxThatIsTooOldForTheVersion() {
        version = "26.1";
        String text = "{a: 1st}";
        assertEquals("1st", underlined(text, single(text)));
        assertEquals("Unquoted strings that start like a number stopped working in Minecraft 1.21.5."
            + " This file is written for 26.1.", single(text).message());

        version = "1.20.1";
        assertEquals(List.of(), diagnose(text));
    }

    @Test
    public void underlinesSingleQuotesBefore1_14() {
        version = "1.12.2";
        String text = "{a: 'x'}";
        assertEquals("'x'", underlined(text, single(text)));
        assertEquals("Single-quoted strings need Minecraft 1.14 or newer. This file is written for 1.12.2.",
            single(text).message());
    }

    @Test
    public void doesNotCallRejectedNumbersText() {
        version = "1.20.1";
        assertEquals("Hexadecimal numbers need Minecraft 1.21.5 or newer. This file is written for 1.20.1.",
            single("[I; 0xFF]").message());
    }

    @Test
    public void underlinesElementsThatSpanLines() {
        version = "1.20.1";
        String text = "[1, {\n  a: 1\n}]";
        assertEquals("{\n  a: 1\n}", underlined(text, single(text)));
    }

    @Test
    public void reportsUnsupportedSyntaxBesideASyntaxError() {
        version = "1.20.1";
        assertEquals(
            List.of(SnbtDiagnosticsProvider.SYNTAX_ERROR, SnbtDiagnosticsProvider.UNSUPPORTED_SYNTAX),
            diagnose("{a: 0xFF, b: }").stream().map(TextEditorDiagnostic::code).sorted().toList());
    }

    @Test
    public void onlyLooksUpTheVersionWhenItMatters() {
        version = "1.20.1";
        assertEquals(List.of(), diagnose("{a: 1b, b: [1, 2], c: \"text\"}"));
        assertEquals(List.of(), requestedFiles);
    }

    private TextEditorDiagnostic single(String text) {
        List<TextEditorDiagnostic> diagnostics = diagnose(text);
        assertEquals(1, diagnostics.size(), diagnostics.toString());
        return diagnostics.getFirst();
    }

    private List<TextEditorDiagnostic> diagnose(String text) {
        DocumentUri uri = DocumentUri.fromPath(directory.resolve("data.snbt"));
        var document = new TextDocumentSnapshot(DocumentId.create(), uri, DocumentVersion.initial(), "snbt",
            DocumentOrigin.original(uri), text, StandardCharsets.UTF_8);
        return provider.compute(document);
    }

    private static String underlined(String text, TextEditorDiagnostic diagnostic) {
        return text.substring(diagnostic.location().range().start, diagnostic.location().range().end);
    }
}
