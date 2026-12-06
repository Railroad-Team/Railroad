package dev.railroadide.railroad.ide.diagnostics;

import dev.railroadide.railroad.ide.diagnostics.EditorDiagnostic.TextEditorDiagnostic;
import dev.railroadide.railroad.ide.language.impl.NbtLanguageSupport;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.document.api.DocumentOrigin;
import dev.railroadide.railroad.ide.sst.document.api.DocumentUri;
import dev.railroadide.railroad.ide.sst.document.api.DocumentVersion;
import dev.railroadide.railroad.ide.sst.document.api.TextDocumentSnapshot;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class SnbtDiagnosticsProviderTest {
    @TempDir
    public Path directory;
    private final SnbtDiagnosticsProvider provider = new SnbtDiagnosticsProvider();

    @BeforeAll
    public static void registerTagTypes() {
        assertNotNull(NbtLanguageSupport.INSTANCE, "registers the NBT tag types");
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

        String array = "[B; 1b, 22, 3b]";
        assertEquals("22", underlined(array, single(array)));
    }

    @Test
    public void underlinesTheQuotedStringWhereParsingFailed() {
        String text = "[1, \"two \\\" three\", 4]";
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
