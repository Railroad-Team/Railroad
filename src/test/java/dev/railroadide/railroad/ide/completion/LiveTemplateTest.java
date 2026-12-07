package dev.railroadide.railroad.ide.completion;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

public class LiveTemplateTest {
    private static final Set<LiveTemplate.Context> BOTH = Set.of(LiveTemplate.Context.STATEMENT,
        LiveTemplate.Context.POSTFIX_STATEMENT);
    private static final Set<LiveTemplate.Context> STATEMENT = Set.of(LiveTemplate.Context.STATEMENT);
    private static final Set<LiveTemplate.Context> POSTFIX = Set.of(LiveTemplate.Context.POSTFIX_STATEMENT);

    @Test
    public void typedKeyTurnsTheExpressionIntoAnEmptyTabStop() {
        var template = new LiveTemplate("sout", "print", "System.out.println($EXPR$);$END$", BOTH, null, Map.of());
        CompletionItem.Template expansion = template.completion(Map.of()).template();

        assertNotNull(expansion);
        assertEquals("System.out.println();", expansion.text());
        assertEquals(List.of(new CompletionItem.TabStop(List.of("System.out.println(".length()), 0)),
            expansion.stops());
        assertEquals("System.out.println();".length(), expansion.caretOffset());
        assertEquals(-1, expansion.replacementStart());
    }

    @Test
    public void postfixKeyInsertsTheReceiverAndPlacesTheCaretAtTheEnd() {
        var template = new LiveTemplate("nn", "not null", "if ($EXPR$ != null) {\n\t$END$\n}", POSTFIX, null,
            Map.of());
        CompletionItem item = template.postfixCompletion("value", 12, Map.of());

        assertEquals(CompletionItem.Kind.TEMPLATE, item.kind());
        assertEquals("nn", item.insertText());
        assertNotNull(item.template());
        assertEquals("if (value != null) {\n\t\n}", item.template().text());
        assertEquals("if (value != null) {\n\t".length(), item.template().caretOffset());
        assertEquals(12, item.template().replacementStart());
        assertTrue(item.template().stops().isEmpty());
    }

    @Test
    public void variablesBecomeLinkedTabStopsInFirstOccurrenceOrderWithTheirDefaults() {
        var template = new LiveTemplate("fori", "loop",
            "for (int $INDEX$ = 0; $INDEX$ < $LIMIT$; $INDEX$++) {\n\t$END$\n}", STATEMENT, null,
            Map.of("INDEX", "\"i\""));
        CompletionItem.Template expansion = template.completion(Map.of()).template();

        assertNotNull(expansion);
        String text = "for (int i = 0; i < ; i++) {\n\t\n}";
        assertEquals(text, expansion.text());
        assertEquals(List.of(
            new CompletionItem.TabStop(List.of(9, 16, 22), 1),
            new CompletionItem.TabStop(List.of(20), 0)), expansion.stops());
        assertEquals(text.indexOf("\n\t") + 2, expansion.caretOffset());
    }

    @Test
    public void postfixReceiverIsNotATabStopButOtherVariablesAre() {
        var template = new LiveTemplate("for", "for each", "for (var $ITEM$ : $EXPR$) {\n\t$END$\n}", POSTFIX,
            "java.lang.Iterable", Map.of("ITEM", "\"item\""));
        CompletionItem.Template expansion = template.postfixCompletion("values", 3, Map.of()).template();

        assertNotNull(expansion);
        assertEquals("for (var item : values) {\n\t\n}", expansion.text());
        assertEquals(List.of(new CompletionItem.TabStop(List.of(9), 4)), expansion.stops());
    }

    @Test
    public void placesTheCaretAtTheEndMarkerOrAfterTheBodyAndKeepsOtherDollarSigns() {
        var marked = new LiveTemplate("psvm", "main", "void main() {\n\t$END$\n}", STATEMENT, null, Map.of());
        var plain = new LiveTemplate("cost", "cost", "String cost = \"$5 or $$\";", STATEMENT, null, Map.of());

        assertEquals("void main() {\n\t".length(), marked.completion(Map.of()).template().caretOffset());
        CompletionItem.Template literal = plain.completion(Map.of()).template();
        assertEquals("String cost = \"$5 or $$\";", literal.text());
        assertEquals(literal.text().length(), literal.caretOffset());
        assertTrue(literal.stops().isEmpty());
    }

    @Test
    public void offersTemplatesOnlyInTheirDeclaredContexts() {
        var statementOnly = new LiveTemplate("brk", "break", "break;", STATEMENT, null, Map.of());
        var postfixOnly = new LiveTemplate("nn", "not null", "if ($EXPR$ != null) {}", POSTFIX, null, Map.of());

        assertTrue(statementOnly.appliesTo(LiveTemplate.Context.STATEMENT));
        assertFalse(statementOnly.appliesTo(LiveTemplate.Context.POSTFIX_STATEMENT));
        assertFalse(postfixOnly.appliesTo(LiveTemplate.Context.STATEMENT));
        assertTrue(postfixOnly.appliesTo(LiveTemplate.Context.POSTFIX_STATEMENT));
        assertFalse(postfixOnly.appliesTo(LiveTemplate.Context.POSTFIX_EXPRESSION));
    }

    @Test
    public void receiverTypesAcceptPrimitiveNamesAndExpressionPostfixNeedsAReceiverToo() {
        var not = new LiveTemplate("not", "negate", "!$EXPR$", Set.of(LiveTemplate.Context.POSTFIX_EXPRESSION),
            "boolean", Map.of());

        assertTrue(not.acceptsReceiver(Set.of("boolean")));
        assertFalse(not.acceptsReceiver(Set.of("int")));
        assertEquals("!flag", not.postfixCompletion("flag", 0, Map.of()).template().text());
        assertThrows(IllegalArgumentException.class, () -> new LiveTemplate("not", "", "!x",
            Set.of(LiveTemplate.Context.POSTFIX_EXPRESSION), null, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new LiveTemplate("main", "", "x", Set.of(
            LiveTemplate.Context.CLASS_MEMBER), "boolean", Map.of()));
    }

    @Test
    public void restrictsPostfixTemplatesToReceiversOfTheRequiredType() {
        var template = new LiveTemplate("for", "for each", "for (var item : $EXPR$) {\n\t$END$\n}", POSTFIX,
            "java.lang.Iterable", Map.of());

        assertTrue(template.acceptsReceiver(Set.of("java.util.ArrayList", "java.lang.Iterable", "java.lang.Object")));
        assertFalse(template.acceptsReceiver(Set.of("java.lang.String", "java.lang.Object")));
    }

    @Test
    public void rejectsInvalidDefinitions() {
        Map<String, String> none = Map.of();
        assertInvalid(" ", "x", STATEMENT, null, none);
        assertInvalid("a b", "x", STATEMENT, null, none);
        assertInvalid("x", "x", Set.of(), null, none);
        assertInvalid("x", "$END$$END$", STATEMENT, null, none);
        assertInvalid("x", "x;", POSTFIX, null, none);
        assertInvalid("x", "x;", STATEMENT, "java.lang.Object", none);
        assertInvalid("x", "$A$;", STATEMENT, null, Map.of("B", "\"b\""));
        assertInvalid("x", "$A$;", STATEMENT, null, Map.of("END", "\"b\""));
        assertInvalid("x", "$EXPR$;", POSTFIX, null, Map.of("EXPR", "\"b\""));
        assertInvalid("x", "$A$;", STATEMENT, null, Map.of("A", "\"a\nb\""));
        assertInvalid("x", "$A$$A$;", STATEMENT, null, none);
        assertInvalid("x", "$A$$A$;", STATEMENT, null, Map.of("A", "className()"));
        assertInvalid("x", "$A$;", STATEMENT, null, Map.of("A", "i"));
        assertInvalid("x", "$A$;", STATEMENT, null, Map.of("A", "upper(\"a\""));
    }

    @Test
    public void defaultsAreComputedWithTheFunctionsAvailableAtTheExpansion() {
        var template = new LiveTemplate("get", "getter", "$TYPE$ get$NAME$()", STATEMENT, null,
            Map.of("TYPE", "\"int\"", "NAME", "capitalize(fieldName())"));
        Map<String, TemplateFunction> functions = Map.of("fieldName", _ -> "count",
            "capitalize", arguments -> TemplateFunctions.capitalize(arguments.getFirst()));

        assertEquals("int getCount()", template.completion(functions).template().text());
        assertEquals("int get()", template.completion(Map.of()).template().text());
    }

    private static void assertInvalid(
        String key,
        String body,
        Set<LiveTemplate.Context> contexts,
        String receiverType,
        Map<String, String> variables
    ) {
        assertThrows(IllegalArgumentException.class,
            () -> new LiveTemplate(key, "", body, contexts, receiverType, variables), body);
    }
}
