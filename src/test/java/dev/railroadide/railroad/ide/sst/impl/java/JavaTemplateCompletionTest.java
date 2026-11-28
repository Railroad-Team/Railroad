package dev.railroadide.railroad.ide.sst.impl.java;

import dev.railroadide.railroad.ide.completion.CompletionItem;
import dev.railroadide.railroad.ide.completion.CompletionResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class JavaTemplateCompletionTest {
    @Test
    public void suggestsTemplatesAtTheStartOfAStatement() {
        assertTemplate("class Example { void run() { so| } }", "so", "sout");
        assertTemplate("class Example { void run() { sout| } }", "sout", "sout");
        assertTemplate("class Example { void run(boolean ready) { if (ready) sout| } }", "sout", "sout");
        assertTemplate("class Example { void run() { int value = 0; serr| } }", "serr", "serr");
    }

    @Test
    public void expandsSoutToAPrintStatementWithATabStopInsideTheParentheses() {
        CompletionItem sout = template(complete("class Example { void run() { sout| } }"), "sout");
        assertNotNull(sout);
        assertEquals(CompletionItem.Kind.TEMPLATE, sout.kind());
        assertNotNull(sout.template());
        assertEquals("System.out.println();", sout.template().text());
        assertEquals(List.of(new CompletionItem.TabStop(List.of("System.out.println(".length()), 0)),
            sout.template().stops());
        assertEquals("System.out.println();".length(), sout.template().caretOffset());
    }

    @Test
    public void offersClassMemberTemplatesOnlyAtTheStartOfAMember() {
        assertTemplate("class Example { psv| }", "psv", "psvm");
        assertTemplate("class Example { int value; psvm| }", "psvm", "psvm");
        CompletionItem psvm = template(complete("class Example { psvm| }"), "psvm");
        assertNotNull(psvm);
        assertEquals("public static void main(String[] args) {\n\t\n}", psvm.template().text());

        assertNull(template(complete("class Example { void run() { psvm| } }"), "psvm"));
        assertNull(template(complete("class Example { void run() { } }\npsvm|"), "psvm"));
        assertNull(template(complete("class Example { psvm| }"), "sout"));
    }

    @Test
    public void offersExpressionPostfixTemplatesInsideExpressionsOnMatchingReceivers() {
        String condition = "class Example { void run(boolean ready) { if (^ready.| ) { } } }";
        CompletionItem not = template(complete(condition.replace("^", "")), "not");
        assertNotNull(not, condition);
        assertEquals("!ready", not.template().text());
        assertEquals(condition.indexOf('^'), not.template().replacementStart());

        assertNotNull(template(complete("class Example { boolean run(boolean a, boolean b) { return a && b.| ; } }"),
            "not"));
        assertNull(template(complete("class Example { void run(int count) { use(count.| ); } }"), "not"));
        assertNull(template(complete("class Example { void run(boolean ready) { use(ready.| ); } }"), "sout"));
    }

    @Test
    public void offersStatementPostfixTemplatesOnPrimitiveReceivers() {
        CompletionItem fori = template(complete("class Example { void run(int count) { count.| } }"), "fori");
        assertNotNull(fori);
        assertEquals("for (int i = 0; i < count; i++) {\n\t\n}", fori.template().text());
        assertNotNull(template(complete("class Example { void run(int count) { count.| } }"), "sout"));
        assertNull(template(complete("class Example { void run(int count) { count.| } }"), "not"));
        assertNull(template(complete("class Item { } class Example { void run(Item item) { item.| } }"), "fori"));
    }

    @Test
    public void varIntroducesALocalWithAnEditableName() {
        CompletionItem var = template(complete("class Item { } class Example { void run(Item item) { item.| } }"),
            "var");
        assertNotNull(var);
        assertEquals("var value = item;", var.template().text());
        assertEquals(List.of(new CompletionItem.TabStop(List.of(4), "value".length())), var.template().stops());
    }

    @Test
    public void offersPostfixForOnlyOnIterableReceivers() {
        String iterable = "abstract class Bag implements Iterable<String> { } "
            + "class Example { void run(Bag values) { values.| } }";
        String item = "class Item { } class Example { void run(Item item) { item.| } }";

        CompletionItem forEach = template(complete(iterable), "for");
        assertNotNull(forEach);
        assertNotNull(forEach.template());
        assertEquals("for (var item : values) {\n\t\n}", forEach.template().text());
        assertNull(template(complete(item), "for"));
    }

    @Test
    public void doesNotSuggestTemplatesOutsideStatementPositions() {
        for (String source : List.of(
            "class Example { sout| }",
            "sout|",
            "class Example { void run() { use(sout|); } }",
            "class Example { void run() { int value = sout|; } }",
            "class Example { void run() { this.sout| } }",
            "class Example { void run() { // sout|\n } }",
            "class Example { void run() { String value = \"sout|\"; } }")) {
            assertNull(template(complete(source), "sout"), source);
        }
    }

    @Test
    public void returnsTemplatesAlongsideMatchingKeywords() {
        CompletionResult result = complete("class Example { void run() { s| } }");
        assertNotNull(result);
        assertNotNull(template(result, "sout"));
        assertTrue(result.items().contains(CompletionItem.keyword("switch")));
    }

    @Test
    public void wrapsAStatementReceiverInAPostfixTemplate() {
        assertPostfix("class Item { } class Example { void run(Item item) { ^item.| } }", "item");
        assertPostfix("class Example { void run() { ^this.| } }", "this");
        assertPostfix("class Item { Item next() { return this; } } class Example { void run(Item item) { "
            + "^item.next().| } }", "item.next()");
        assertPostfix("class Item { } class Example { void run(Item item) {\n    ^item\n        .| } }", "item");
    }

    @Test
    public void postfixTemplatesReplaceFromTheReceiverAndPlaceTheCaretAfterTheStatement() {
        String source = "class Item { } class Example { void run(Item item) { item.| } }";
        CompletionItem sout = template(complete(source), "sout");
        assertNotNull(sout);
        assertNotNull(sout.template());
        assertEquals(source.indexOf("item."), sout.template().replacementStart());
        assertEquals("System.out.println(item);", sout.template().text());
        assertEquals(sout.template().text().length(), sout.template().caretOffset());
    }

    @Test
    public void doesNotOfferPostfixTemplatesOutsideStatementsOrOnTypes() {
        for (String source : List.of(
            "class Item { } class Example { void run(Item item) { use(item.|); } }",
            "class Item { } class Example { void run(Item item) { Object value = item.|; } }",
            "class Item { Item next() { return this; } } class Example { void run(Item item) { "
                + "item.next(item.|); } }",
            "class Example { static void helper() { } void run() { Example.| } }")) {
            assertNull(template(complete(source), "sout"), source);
        }
    }

    private static void assertPostfix(String source, String expression) {
        CompletionItem sout = template(complete(source.replace("^", "")), "sout");
        assertNotNull(sout, source);
        assertNotNull(sout.template(), source);
        assertEquals(source.indexOf('^'), sout.template().replacementStart(), source);
        assertEquals("System.out.println(" + expression + ");", sout.template().text(), source);
    }

    private static void assertTemplate(String source, String prefix, String abbreviation) {
        CompletionResult result = complete(source);
        assertNotNull(result, source);
        assertEquals(source.indexOf('|') - prefix.length(), result.replacementStart(), source);
        assertNotNull(template(result, abbreviation), source);
    }

    private static CompletionItem template(CompletionResult result, String abbreviation) {
        if (result == null)
            return null;

        return result.items().stream()
            .filter(item -> item.kind() == CompletionItem.Kind.TEMPLATE && item.insertText().equals(abbreviation))
            .findFirst()
            .orElse(null);
    }

    private static CompletionResult complete(String source) {
        int caret = source.indexOf('|');
        return JavaSemanticCompletionEngine.compute(source.replace("|", ""), caret - 1, null);
    }
}
