package dev.railroadide.railroad.ide.completion;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text expanded from a short key, either typed on its own or as a postfix selector on an expression.
 * <p>
 * The body refers to variables as {@code $NAME$}, where a name starts with a letter or underscore. Every variable
 * other than {@value #EXPRESSION_NAME} and {@value #END_NAME} is a tab stop: it is filled with its default value from
 * {@link #variables()}, or left empty, and the stops are visited with Tab in the order in which they first occur.
 * Defaults are {@link TemplateExpression}s, such as {@code "i"} or {@code capitalize(className())}, computed with the
 * functions available where the template is expanded; line breaks in a computed default are replaced with spaces.
 * Repeated occurrences of a variable are linked, so editing the first repeats the edit in the others. The caret
 * finally moves to {@value #END}, or after the body when there is no {@value #END}.
 * <p>
 * In the postfix forms {@value #EXPRESSION} is replaced with the receiver expression. When the key is typed on its
 * own it is an empty tab stop. Any other {@code $} is inserted as written. Lines of the body follow the indentation
 * rules of {@link CompletionItem.Template}.
 *
 * @param key text typed to expand the template
 * @param description summary displayed beside the key
 * @param body text inserted in place of the key
 * @param contexts positions at which the template is offered
 * @param receiverType qualified name of the type that a postfix receiver must have or extend, or the name of a
 *            primitive type that it must have, or {@code null} to accept any receiver
 * @param variables {@link TemplateExpression}s computing the default values of tab stop variables, keyed by variable
 *            name
 */
public record LiveTemplate(
    String key,
    String description,
    String body,
    Set<Context> contexts,
    @Nullable String receiverType,
    Map<String, String> variables
) {
    /**
     * Name of the variable replaced with the receiver expression of a postfix expansion.
     */
    public static final String EXPRESSION_NAME = "EXPR";
    /**
     * Name of the variable marking the final caret position.
     */
    public static final String END_NAME = "END";
    /**
     * Variable replaced with the receiver expression of a postfix expansion.
     */
    public static final String EXPRESSION = "$" + EXPRESSION_NAME + "$";
    /**
     * Variable marking the final caret position.
     */
    public static final String END = "$" + END_NAME + "$";

    private static final Pattern VARIABLE = Pattern.compile("\\$([A-Za-z_][A-Za-z0-9_]*)\\$");

    /**
     * Positions at which a template can be offered.
     */
    public enum Context {
        /**
         * The start of a statement.
         */
        STATEMENT,
        /**
         * The start of a member declaration in a type body.
         */
        CLASS_MEMBER,
        /**
         * A selector following an expression that begins a statement, which the expansion replaces as a whole.
         */
        POSTFIX_STATEMENT,
        /**
         * A selector following any expression, which the expansion replaces with another expression.
         */
        POSTFIX_EXPRESSION;

        /**
         * Returns whether the context is a selector on a receiver expression.
         *
         * @return whether this is a postfix context
         */
        public boolean isPostfix() {
            return this == POSTFIX_STATEMENT || this == POSTFIX_EXPRESSION;
        }
    }

    /**
     * Validates the template definition.
     *
     * @param key text typed to expand the template
     * @param description summary displayed beside the key
     * @param body text inserted in place of the key
     * @param contexts positions at which the template is offered
     * @param receiverType qualified name of the required postfix receiver type, or {@code null} for any receiver
     * @param variables expressions computing the default values of tab stop variables, keyed by variable name
     * @throws IllegalArgumentException if the key is blank or contains whitespace, no context is given, the body
     *             marks the caret more than once, a postfix template has no {@value #EXPRESSION}, a receiver type is
     *             given without a postfix context, a default belongs to a variable that the body does not use as a
     *             tab stop, is not a valid expression or is a multi-line literal, or two occurrences of a variable
     *             cannot be told apart
     */
    public LiveTemplate {
        if (key.isBlank() || key.codePoints().anyMatch(Character::isWhitespace))
            throw new IllegalArgumentException("Live template key must be a single word");

        contexts = Set.copyOf(contexts);
        if (contexts.isEmpty())
            throw new IllegalArgumentException("Live template '" + key + "' has no context");

        variables = Map.copyOf(variables);
        List<String> names = variableNames(body);
        if (names.stream().filter(END_NAME::equals).count() > 1)
            throw new IllegalArgumentException("Live template '" + key + "' uses " + END + " more than once");

        boolean postfix = contexts.stream().anyMatch(Context::isPostfix);
        if (postfix && !names.contains(EXPRESSION_NAME))
            throw new IllegalArgumentException("Postfix live template '" + key + "' does not use " + EXPRESSION);

        if (receiverType != null && !postfix)
            throw new IllegalArgumentException("Live template '" + key + "' restricts a receiver without a postfix "
                + "context");

        for (Map.Entry<String, String> variable : variables.entrySet()) {
            String name = variable.getKey();
            if (name.equals(EXPRESSION_NAME) || name.equals(END_NAME) || !names.contains(name))
                throw new IllegalArgumentException("Live template '" + key + "' has a default for '" + name
                    + "', which is not one of its tab stops");

            String literal;
            try {
                literal = TemplateExpression.parse(variable.getValue()).evaluate(Map.of());
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("Live template '" + key + "' has an invalid default for '" + name
                    + "': " + exception.getMessage(), exception);
            }

            if (literal.indexOf('\n') >= 0 || literal.indexOf('\r') >= 0)
                throw new IllegalArgumentException("Live template '" + key + "' has a multi-line default for '"
                    + name + "'");
        }

        // Without functions every call is empty, which is the case most likely to leave occurrences indistinct.

        Map<String, String> literals = evaluate(variables, Map.of());
        expand(body, literals, null, -1);
        if (postfix) {
            expand(body, literals, "expr", 0);
        }
    }

    /**
     * Returns whether the template is offered in a context.
     *
     * @param context position being completed
     * @return whether the template applies
     */
    public boolean appliesTo(Context context) {
        return contexts.contains(context);
    }

    /**
     * Returns whether the template's receiver type admits a postfix receiver.
     *
     * @param receiverTypes qualified names of the receiver's type and all of its supertypes, or only the name of its
     *            primitive type
     * @return whether the template places no restriction on the receiver or the receiver satisfies it
     */
    public boolean acceptsReceiver(Set<String> receiverTypes) {
        return receiverType == null || receiverTypes.contains(receiverType);
    }

    /**
     * Creates the suggestion expanding the key typed on its own.
     *
     * @param functions functions available to the variables' default expressions, keyed by name
     * @return a template suggestion replacing the typed key
     */
    public CompletionItem completion(Map<String, TemplateFunction> functions) {
        return CompletionItem.template(key, description, expand(body, evaluate(variables, functions), null, -1));
    }

    /**
     * Creates the suggestion expanding the key typed as a selector on an expression.
     *
     * @param expression source text of the receiver expression
     * @param expressionStart offset in the requested document at which the receiver begins
     * @param functions functions available to the variables' default expressions, keyed by name
     * @return a template suggestion replacing the receiver, the separator and the typed key
     */
    public CompletionItem postfixCompletion(
        String expression,
        int expressionStart,
        Map<String, TemplateFunction> functions
    ) {
        return CompletionItem.template(key, description,
            expand(body, evaluate(variables, functions), expression, expressionStart));
    }

    private static Map<String, String> evaluate(
        Map<String, String> variables,
        Map<String, TemplateFunction> functions
    ) {
        Map<String, String> values = new LinkedHashMap<>();
        variables.forEach((name, expression) -> values.put(name,
            TemplateExpression.parse(expression).evaluate(functions).replaceAll("[\r\n]+", " ")));
        return values;
    }

    private static List<String> variableNames(String body) {
        List<String> names = new ArrayList<>();
        Matcher matcher = VARIABLE.matcher(body);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }

        return names;
    }

    private static CompletionItem.Template expand(
        String body,
        Map<String, String> defaults,
        @Nullable String expression,
        int replacementStart
    ) {
        var text = new StringBuilder();
        Map<String, List<Integer>> occurrences = new LinkedHashMap<>();
        int endOffset = -1;
        int literalStart = 0;
        Matcher matcher = VARIABLE.matcher(body);
        while (matcher.find()) {
            text.append(body, literalStart, matcher.start());
            literalStart = matcher.end();
            String name = matcher.group(1);
            if (name.equals(END_NAME)) {
                endOffset = text.length();
            } else if (name.equals(EXPRESSION_NAME) && expression != null) {
                text.append(expression);
            } else {
                occurrences.computeIfAbsent(name, _ -> new ArrayList<>()).add(text.length());
                text.append(defaults.getOrDefault(name, ""));
            }
        }

        text.append(body, literalStart, body.length());
        List<CompletionItem.TabStop> stops = occurrences.entrySet().stream()
            .map(entry -> new CompletionItem.TabStop(entry.getValue(),
                defaults.getOrDefault(entry.getKey(), "").length()))
            .toList();
        return new CompletionItem.Template(text.toString(), endOffset >= 0 ? endOffset : text.length(), List.of(),
            replacementStart, stops);
    }
}
