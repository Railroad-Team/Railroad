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
 * Repeated occurrences of a variable are linked, so editing the first repeats the edit in the others. The caret
 * finally moves to {@value #END}, or after the body when there is no {@value #END}.
 * <p>
 * In the {@link Context#POSTFIX} form {@value #EXPRESSION} is replaced with the receiver expression. In every other
 * form it is an empty tab stop. Any other {@code $} is inserted as written. Lines of the body follow the indentation
 * rules of {@link CompletionItem.Template}.
 *
 * @param key text typed to expand the template
 * @param description summary displayed beside the key
 * @param body text inserted in place of the key
 * @param contexts positions at which the template is offered
 * @param receiverType qualified name of the type that a postfix receiver must have or extend, or {@code null} to
 *            accept any receiver
 * @param variables default values of tab stop variables, keyed by variable name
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
         * A selector following an expression that begins a statement.
         */
        POSTFIX
    }

    /**
     * Validates the template definition.
     *
     * @param key text typed to expand the template
     * @param description summary displayed beside the key
     * @param body text inserted in place of the key
     * @param contexts positions at which the template is offered
     * @param receiverType qualified name of the required postfix receiver type, or {@code null} for any receiver
     * @param variables default values of tab stop variables, keyed by variable name
     * @throws IllegalArgumentException if the key is blank or contains whitespace, no context is given, the body
     *             marks the caret more than once, a postfix template has no {@value #EXPRESSION}, a receiver type is
     *             given without the postfix context, a default value belongs to a variable that the body does not use
     *             as a tab stop or spans lines, or two occurrences of a variable cannot be told apart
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

        if (contexts.contains(Context.POSTFIX) && !names.contains(EXPRESSION_NAME))
            throw new IllegalArgumentException("Postfix live template '" + key + "' does not use " + EXPRESSION);

        if (receiverType != null && !contexts.contains(Context.POSTFIX))
            throw new IllegalArgumentException("Live template '" + key + "' restricts a receiver without "
                + Context.POSTFIX);

        for (Map.Entry<String, String> variable : variables.entrySet()) {
            String name = variable.getKey();
            if (name.equals(EXPRESSION_NAME) || name.equals(END_NAME) || !names.contains(name))
                throw new IllegalArgumentException("Live template '" + key + "' has a default for '" + name
                    + "', which is not one of its tab stops");

            if (variable.getValue().indexOf('\n') >= 0 || variable.getValue().indexOf('\r') >= 0)
                throw new IllegalArgumentException("Live template '" + key + "' has a multi-line default for '"
                    + name + "'");
        }

        expand(body, variables, null, -1);
        if (contexts.contains(Context.POSTFIX)) {
            expand(body, variables, "expr", 0);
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
     * Returns whether the template accepts a postfix receiver.
     *
     * @param receiverTypes qualified names of the receiver's type and all of its supertypes
     * @return whether the template is a postfix template accepting the receiver
     */
    public boolean acceptsReceiver(Set<String> receiverTypes) {
        return appliesTo(Context.POSTFIX) && (receiverType == null || receiverTypes.contains(receiverType));
    }

    /**
     * Creates the suggestion expanding the key typed on its own.
     *
     * @return a template suggestion replacing the typed key
     */
    public CompletionItem completion() {
        return CompletionItem.template(key, description, expand(body, variables, null, -1));
    }

    /**
     * Creates the suggestion expanding the key typed as a selector on an expression.
     *
     * @param expression source text of the receiver expression
     * @param expressionStart offset in the requested document at which the receiver begins
     * @return a template suggestion replacing the receiver, the separator and the typed key
     */
    public CompletionItem postfixCompletion(String expression, int expressionStart) {
        return CompletionItem.template(key, description, expand(body, variables, expression, expressionStart));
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
        Map<String, String> variables,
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
                text.append(variables.getOrDefault(name, ""));
            }
        }

        text.append(body, literalStart, body.length());
        List<CompletionItem.TabStop> stops = occurrences.entrySet().stream()
            .map(entry -> new CompletionItem.TabStop(entry.getValue(),
                variables.getOrDefault(entry.getKey(), "").length()))
            .toList();
        return new CompletionItem.Template(text.toString(), endOffset >= 0 ? endOffset : text.length(), List.of(),
            replacementStart, stops);
    }
}
