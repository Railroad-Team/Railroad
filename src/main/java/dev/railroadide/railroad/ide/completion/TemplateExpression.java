package dev.railroadide.railroad.ide.completion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Expression computing the default value of a live template variable.
 * <p>
 * An expression is either a string literal in double quotes, in which {@code \"} and {@code \\} escape a quote and a
 * backslash, or a call of a {@link TemplateFunction} such as {@code capitalize(className())}, whose arguments are
 * themselves expressions separated by commas.
 */
public sealed interface TemplateExpression {
    /**
     * Parses an expression.
     *
     * @param source expression text
     * @return the parsed expression
     * @throws IllegalArgumentException if the text is not a single valid expression
     */
    static TemplateExpression parse(String source) {
        var parser = new Parser(source);
        TemplateExpression expression = parser.expression();
        parser.skipWhitespace();
        if (!parser.atEnd())
            throw parser.error("Unexpected text after the expression");

        return expression;
    }

    /**
     * Computes the expression's value.
     * <p>
     * A call of a function that is not available evaluates to an empty string, since the functions offered depend on
     * where a template is expanded.
     *
     * @param functions functions available at the expansion, keyed by name
     * @return the computed text
     */
    String evaluate(Map<String, TemplateFunction> functions);

    /**
     * A string literal.
     *
     * @param value literal text without quotes or escapes
     */
    record Literal(String value) implements TemplateExpression {
        @Override
        public String evaluate(Map<String, TemplateFunction> functions) {
            return value;
        }
    }

    /**
     * A function call.
     *
     * @param name function name
     * @param arguments argument expressions
     */
    record Call(String name, List<TemplateExpression> arguments) implements TemplateExpression {
        /**
         * Copies the arguments.
         *
         * @param name function name
         * @param arguments argument expressions
         */
        public Call {
            arguments = List.copyOf(arguments);
        }

        @Override
        public String evaluate(Map<String, TemplateFunction> functions) {
            TemplateFunction function = functions.get(name);
            if (function == null)
                return "";

            List<String> values = arguments.stream().map(argument -> argument.evaluate(functions)).toList();
            String result = function.apply(values);
            return result == null ? "" : result;
        }
    }

    /**
     * Parses quoted literals and nested function calls for {@link TemplateExpression#parse(String)}.
     */
    final class Parser {
        private final String source;
        private int offset;

        private Parser(String source) {
            this.source = source;
        }

        private TemplateExpression expression() {
            skipWhitespace();
            if (atEnd())
                throw error("Expected a string or a function call");

            if (source.charAt(offset) == '"')
                return literal();

            if (!Character.isJavaIdentifierStart(source.charAt(offset)))
                throw error("Expected a string or a function call");

            int nameStart = offset;
            while (!atEnd() && Character.isJavaIdentifierPart(source.charAt(offset))) {
                offset++;
            }

            String name = source.substring(nameStart, offset);
            skipWhitespace();
            expect('(');
            List<TemplateExpression> arguments = new ArrayList<>();
            skipWhitespace();
            if (!atEnd() && source.charAt(offset) == ')') {
                offset++;
                return new Call(name, arguments);
            }

            while (true) {
                arguments.add(expression());
                skipWhitespace();
                if (!atEnd() && source.charAt(offset) == ',') {
                    offset++;
                    continue;
                }

                expect(')');
                return new Call(name, arguments);
            }
        }

        private Literal literal() {
            offset++;
            var value = new StringBuilder();
            while (!atEnd()) {
                char current = source.charAt(offset++);
                if (current == '"')
                    return new Literal(value.toString());

                if (current == '\\') {
                    if (atEnd())
                        break;

                    char escaped = source.charAt(offset++);
                    if (escaped != '"' && escaped != '\\')
                        throw error("Only \\\" and \\\\ may be escaped");

                    value.append(escaped);
                } else {
                    value.append(current);
                }
            }

            throw error("Unterminated string");
        }

        private void expect(char expected) {
            if (atEnd() || source.charAt(offset) != expected)
                throw error("Expected '" + expected + "'");

            offset++;
        }

        private void skipWhitespace() {
            while (!atEnd() && Character.isWhitespace(source.charAt(offset))) {
                offset++;
            }
        }

        private boolean atEnd() {
            return offset >= source.length();
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at offset " + offset + " in '" + source + "'");
        }
    }
}
