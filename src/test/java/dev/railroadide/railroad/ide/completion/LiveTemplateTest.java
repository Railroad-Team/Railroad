package dev.railroadide.railroad.ide.completion;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class LiveTemplateTest {
    private static final Set<LiveTemplate.Context> BOTH = Set.of(LiveTemplate.Context.STATEMENT,
        LiveTemplate.Context.POSTFIX);

    @Test
    public void typedKeyLeavesTheExpressionEmptyAndPlacesTheCaretThere() {
        var template = new LiveTemplate("sout", "print", "System.out.println($EXPR$);$END$", BOTH, null);
        CompletionItem.Template expansion = template.completion().template();

        assertNotNull(expansion);
        assertEquals("System.out.println();", expansion.text());
        assertEquals("System.out.println(".length(), expansion.caretOffset());
        assertEquals(-1, expansion.replacementStart());
    }

    @Test
    public void postfixKeyInsertsTheReceiverAndPlacesTheCaretAtTheEnd() {
        var template = new LiveTemplate("nn", "not null", "if ($EXPR$ != null) {\n\t$END$\n}",
            Set.of(LiveTemplate.Context.POSTFIX), null);
        CompletionItem item = template.postfixCompletion("value", 12);

        assertEquals(CompletionItem.Kind.TEMPLATE, item.kind());
        assertEquals("nn", item.insertText());
        assertNotNull(item.template());
        assertEquals("if (value != null) {\n\t\n}", item.template().text());
        assertEquals("if (value != null) {\n\t".length(), item.template().caretOffset());
        assertEquals(12, item.template().replacementStart());
    }

    @Test
    public void placesTheCaretAtTheEndMarkerOrAfterTheBody() {
        var marked = new LiveTemplate("psvm", "main", "void main() {\n\t$END$\n}",
            Set.of(LiveTemplate.Context.STATEMENT), null);
        var plain = new LiveTemplate("brk", "break", "break;", Set.of(LiveTemplate.Context.STATEMENT), null);

        assertEquals("void main() {\n\t".length(), marked.completion().template().caretOffset());
        assertEquals("break;".length(), plain.completion().template().caretOffset());
    }

    @Test
    public void offersTemplatesOnlyInTheirDeclaredContexts() {
        var statementOnly = new LiveTemplate("brk", "break", "break;", Set.of(LiveTemplate.Context.STATEMENT), null);
        var postfixOnly = new LiveTemplate("nn", "not null", "if ($EXPR$ != null) {}",
            Set.of(LiveTemplate.Context.POSTFIX), null);

        assertTrue(statementOnly.appliesTo(LiveTemplate.Context.STATEMENT));
        assertFalse(statementOnly.acceptsReceiver(Set.of("java.lang.Object")));
        assertFalse(postfixOnly.appliesTo(LiveTemplate.Context.STATEMENT));
        assertTrue(postfixOnly.acceptsReceiver(Set.of("java.lang.Object")));
    }

    @Test
    public void restrictsPostfixTemplatesToReceiversOfTheRequiredType() {
        var template = new LiveTemplate("for", "for each", "for (var item : $EXPR$) {\n\t$END$\n}",
            Set.of(LiveTemplate.Context.POSTFIX), "java.lang.Iterable");

        assertTrue(template.acceptsReceiver(Set.of("java.util.ArrayList", "java.lang.Iterable", "java.lang.Object")));
        assertFalse(template.acceptsReceiver(Set.of("java.lang.String", "java.lang.Object")));
    }

    @Test
    public void rejectsInvalidDefinitions() {
        Set<LiveTemplate.Context> statement = Set.of(LiveTemplate.Context.STATEMENT);
        Set<LiveTemplate.Context> postfix = Set.of(LiveTemplate.Context.POSTFIX);

        assertThrows(IllegalArgumentException.class, () -> new LiveTemplate(" ", "", "x", statement, null));
        assertThrows(IllegalArgumentException.class, () -> new LiveTemplate("a b", "", "x", statement, null));
        assertThrows(IllegalArgumentException.class, () -> new LiveTemplate("x", "", "x", Set.of(), null));
        assertThrows(IllegalArgumentException.class, () -> new LiveTemplate("x", "", "$END$$END$", statement, null));
        assertThrows(IllegalArgumentException.class, () -> new LiveTemplate("x", "", "x;", postfix, null));
        assertThrows(IllegalArgumentException.class,
            () -> new LiveTemplate("x", "", "x;", statement, "java.lang.Object"));
    }
}
