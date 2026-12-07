package dev.railroadide.railroad.ide.completion;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class TemplateExpressionTest {
    @Test
    public void parsesLiteralsWithEscapesAndNestedCalls() {
        assertEquals(new TemplateExpression.Literal("say \"hi\" \\ bye"),
            TemplateExpression.parse(" \"say \\\"hi\\\" \\\\ bye\" "));
        assertEquals(new TemplateExpression.Call("concat", List.of(
            new TemplateExpression.Call("upper", List.of(new TemplateExpression.Literal("a"))),
            new TemplateExpression.Literal("b"),
            new TemplateExpression.Call("date", List.of()))),
            TemplateExpression.parse("concat( upper(\"a\") , \"b\", date ( ) )"));
    }

    @Test
    public void evaluatesCallsWithTheGivenFunctionsAndTreatsUnknownOnesAsEmpty() {
        TemplateExpression expression = TemplateExpression.parse("concat(\"get\", capitalize(name()), missing())");
        Map<String, TemplateFunction> functions = Map.of(
            "concat", arguments -> String.join("", arguments),
            "capitalize", arguments -> TemplateFunctions.capitalize(arguments.getFirst()),
            "name", _ -> "count");

        assertEquals("getCount", expression.evaluate(functions));
        assertEquals("", expression.evaluate(Map.of()));
        assertEquals("", TemplateExpression.parse("nothing()").evaluate(Map.of("nothing", _ -> null)));
    }

    @Test
    public void rejectsMalformedExpressions() {
        for (String source : List.of("", "name", "\"open", "call(", "call(\"a\" \"b\")", "\"a\" \"b\"", "1()",
            "\"bad \\n escape\"", "call(,)")) {
            assertThrows(IllegalArgumentException.class, () -> TemplateExpression.parse(source), source);
        }
    }
}
