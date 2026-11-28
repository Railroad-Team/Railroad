package dev.railroadide.railroad.ide.completion;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * Text expanded from a short key, either typed on its own or as a postfix selector on an expression.
 * <p>
 * The body may contain the variables {@value #EXPRESSION} and {@value #END}. In the {@link Context#POSTFIX} form
 * {@value #EXPRESSION} is replaced with the receiver expression and the caret is placed at {@value #END}. In every
 * other form {@value #EXPRESSION} is left empty and the caret is placed where it first occurred, or at
 * {@value #END} when the body has no expression. Without either variable the caret is placed after the body. Lines
 * of the body follow the indentation rules of {@link CompletionItem.Template}.
 *
 * @param key text typed to expand the template
 * @param description summary displayed beside the key
 * @param body text inserted in place of the key
 * @param contexts positions at which the template is offered
 * @param receiverType qualified name of the type that a postfix receiver must have or extend, or {@code null} to
 *            accept any receiver
 */
public record LiveTemplate(
    String key,
    String description,
    String body,
    Set<Context> contexts,
    @Nullable String receiverType
) {
    /**
     * Variable replaced with the receiver expression of a postfix expansion.
     */
    public static final String EXPRESSION = "$EXPR$";
    /**
     * Variable marking the caret position after expansion.
     */
    public static final String END = "$END$";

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
     * @throws IllegalArgumentException if the key is blank or contains whitespace, no context is given, the body
     *             marks the caret more than once, a postfix template has no {@value #EXPRESSION} or a receiver type is
     *             given
     *             without the postfix context
     */
    public LiveTemplate {
        if (key.isBlank() || key.codePoints().anyMatch(Character::isWhitespace))
            throw new IllegalArgumentException("Live template key must be a single word");

        contexts = Set.copyOf(contexts);
        if (contexts.isEmpty())
            throw new IllegalArgumentException("Live template '" + key + "' has no context");

        if (body.indexOf(END) != body.lastIndexOf(END))
            throw new IllegalArgumentException("Live template '" + key + "' uses " + END + " more than once");

        if (contexts.contains(Context.POSTFIX) && !body.contains(EXPRESSION))
            throw new IllegalArgumentException("Postfix live template '" + key + "' does not use " + EXPRESSION);

        if (receiverType != null && !contexts.contains(Context.POSTFIX))
            throw new IllegalArgumentException("Live template '" + key + "' restricts a receiver without "
                + Context.POSTFIX);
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
        return CompletionItem.template(key, description, expand("", true, -1));
    }

    /**
     * Creates the suggestion expanding the key typed as a selector on an expression.
     *
     * @param expression source text of the receiver expression
     * @param expressionStart offset in the requested document at which the receiver begins
     * @return a template suggestion replacing the receiver, the separator and the typed key
     */
    public CompletionItem postfixCompletion(String expression, int expressionStart) {
        return CompletionItem.template(key, description, expand(expression, false, expressionStart));
    }

    private CompletionItem.Template expand(String expression, boolean caretAtExpression, int replacementStart) {
        var text = new StringBuilder();
        int expressionOffset = -1;
        int endOffset = -1;
        int index = 0;
        while (index < body.length()) {
            if (body.startsWith(EXPRESSION, index)) {
                if (expressionOffset < 0) {
                    expressionOffset = text.length();
                }

                text.append(expression);
                index += EXPRESSION.length();
            } else if (body.startsWith(END, index)) {
                endOffset = text.length();
                index += END.length();
            } else {
                text.append(body.charAt(index++));
            }
        }

        int caret = caretAtExpression && expressionOffset >= 0
            ? expressionOffset
            : endOffset >= 0 ? endOffset : text.length();
        return new CompletionItem.Template(text.toString(), caret, List.of(), replacementStart);
    }
}
