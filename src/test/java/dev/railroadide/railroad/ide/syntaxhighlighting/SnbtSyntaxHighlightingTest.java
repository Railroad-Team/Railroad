package dev.railroadide.railroad.ide.syntaxhighlighting;

import org.fxmisc.richtext.model.StyleSpan;
import org.fxmisc.richtext.model.StyleSpans;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class SnbtSyntaxHighlightingTest {
    @Test
    public void highlightsEveryKindOfToken() {
        String text = "{id: \"minecraft:stone\", Count: 1b, 'name': 'x', tags: [a, true], data: [I; 1, -2],"
            + " f: 1.5f, s: 01}";

        assertEquals(List.of(
            "name:id", "string:\"minecraft:stone\"",
            "name:Count", "number:1b",
            "name:'name'", "string:'x'",
            "name:tags", "string:a", "keyword:true",
            "name:data", "keyword:I;", "number:1", "number:-2",
            "name:f", "number:1.5f",
            "name:s", "string:01"), styled(text));
    }

    @Test
    public void recognisesKeysWithWhitespaceBeforeTheColon() {
        assertEquals(List.of("name:a", "number:1", "name:\"b c\"", "number:2.5"),
            styled("{ a  : 1,\n  \"b c\"\n  : 2.5 }"));
    }

    @Test
    public void highlightsEveryNumberFormTheParserAccepts() {
        assertEquals(List.of("number:1b", "number:2S", "number:3", "number:4L", "number:5.5f", "number:6D",
            "number:.5", "number:3.", "number:1.5e3", "number:+7", "number:128b"),
            styled("[1b, 2S, 3, 4L, 5.5f, 6D, .5, 3., 1.5e3, +7, 128b]"));
        assertEquals(List.of("number:0xFF", "number:0b1", "number:1_0", "number:240ub", "number:1e5"),
            styled("[0xFF, 0b1, 1_0, 240ub, 1e5]"));
    }

    @Test
    public void highlightsOperations() {
        assertEquals(List.of("keyword:bool", "number:1", "keyword:uuid", "string:\"x\"", "string:bool"),
            styled("[bool(1), uuid (\"x\"), bool]"));
    }

    @Test
    public void highlightsEscapedQuotesAsPartOfTheString() {
        assertEquals(List.of("string:\"say \\\"hi\\\"\"", "string:'it\\'s'"),
            styled("[\"say \\\"hi\\\"\", 'it\\'s']"));
    }

    @Test
    public void highlightsBooleansInAnyCase() {
        assertEquals(List.of("keyword:TRUE", "keyword:False", "string:truex"), styled("[TRUE, False, truex]"));
    }

    @Test
    public void onlyTreatsTypedPrefixesDirectlyAfterABracketAsArrays() {
        assertEquals(List.of("keyword:B;", "keyword:L;"), styled("[[B;], [L;]]"));
        assertEquals(List.of("string:B"), styled("[ B;]"));
    }

    @Test
    public void coversTheWholeText() {
        for (String text : List.of("", "   ", "{a: 1}", "{a: \"unterminated", "[B; 1b, 2b]\n")) {
            StyleSpans<Collection<String>> spans = SnbtSyntaxHighlighting.computeHighlighting(text);
            assertEquals(text.length(), spans.length(), text);
        }
    }

    private static List<String> styled(String text) {
        StyleSpans<Collection<String>> spans = SnbtSyntaxHighlighting.computeHighlighting(text);
        List<String> styled = new ArrayList<>();
        int position = 0;
        for (StyleSpan<Collection<String>> span : spans) {
            if (!span.getStyle().isEmpty()) {
                styled.add(String.join(" ", span.getStyle()) + ":" + text.substring(position,
                    position + span.getLength()));
            }

            position += span.getLength();
        }

        return styled;
    }
}
