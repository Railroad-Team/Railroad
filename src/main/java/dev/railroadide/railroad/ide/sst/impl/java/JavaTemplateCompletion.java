package dev.railroadide.railroad.ide.sst.impl.java;

import dev.railroadide.railroad.ide.completion.CompletionItem;
import dev.railroadide.railroad.ide.completion.CompletionResult;
import dev.railroadide.railroad.ide.completion.LiveTemplate;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxNode;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxToken;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxTree;
import dev.railroadide.railroad.utility.NameMatcher;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Supplies live template candidates for the Java positions that a template declares.
 */
public final class JavaTemplateCompletion {
    private static final Set<LiveTemplate.Context> STATEMENT_OR_POSTFIX = Set.of(LiveTemplate.Context.STATEMENT,
        LiveTemplate.Context.POSTFIX_STATEMENT);
    private static final List<LiveTemplate> TEMPLATES = List.of(
        new LiveTemplate("sout", "System.out.println()", "System.out.println($EXPR$);$END$", STATEMENT_OR_POSTFIX,
            null, Map.of()),
        new LiveTemplate("serr", "System.err.println()", "System.err.println($EXPR$);$END$", STATEMENT_OR_POSTFIX,
            null, Map.of()),
        new LiveTemplate("fori", "for (int i = 0; i < ...; i++)",
            "for (int $INDEX$ = 0; $INDEX$ < $EXPR$; $INDEX$++) {\n\t$END$\n}", STATEMENT_OR_POSTFIX, "int",
            Map.of("INDEX", "i")),
        new LiveTemplate("for", "for (var item : expr)", "for (var $ITEM$ : $EXPR$) {\n\t$END$\n}",
            Set.of(LiveTemplate.Context.POSTFIX_STATEMENT), "java.lang.Iterable", Map.of("ITEM", "item")),
        new LiveTemplate("var", "var value = expr;", "var $NAME$ = $EXPR$;$END$",
            Set.of(LiveTemplate.Context.POSTFIX_STATEMENT), null, Map.of("NAME", "value")),
        new LiveTemplate("not", "!expr", "!$EXPR$", Set.of(LiveTemplate.Context.POSTFIX_EXPRESSION), "boolean",
            Map.of()),
        new LiveTemplate("psvm", "public static void main(String[] args)",
            "public static void main(String[] args) {\n\t$END$\n}", Set.of(LiveTemplate.Context.CLASS_MEMBER), null,
            Map.of()));

    private JavaTemplateCompletion() {
    }

    /**
     * Completes a template key alongside the other names at a typed prefix.
     *
     * @param tree parsed source
     * @param node syntax node at the trigger offset
     * @param triggerAt offset of the triggering character
     * @return template suggestions, or {@code null} when there are none
     */
    public static @Nullable CompletionResult complete(SyntaxTree tree, @Nullable SyntaxNode node, int triggerAt) {
        SyntaxToken token = JavaKeywordCompletion.unqualifiedNameToken(tree, node, triggerAt);
        if (token == null)
            return null;

        LiveTemplate.Context context;
        if (JavaKeywordCompletion.isStatementStart(token)) {
            context = LiveTemplate.Context.STATEMENT;
        } else if (JavaKeywordCompletion.isMemberStart(token)) {
            context = LiveTemplate.Context.CLASS_MEMBER;
        } else
            return null;

        String prefix = tree.documentSnapshot().text().substring(token.start(), triggerAt + 1);
        List<CompletionItem> items = TEMPLATES.stream()
            .filter(template -> template.appliesTo(context) && NameMatcher.matches(prefix, template.key()))
            .map(LiveTemplate::completion)
            .toList();
        return items.isEmpty() ? null : new CompletionResult(token.start(), items);
    }

    /**
     * Completes postfix templates after the dot that follows a value expression.
     * <p>
     * {@link LiveTemplate.Context#POSTFIX_STATEMENT} templates are only offered when the receiver begins an
     * expression statement, so that replacing it yields a complete statement.
     * {@link LiveTemplate.Context#POSTFIX_EXPRESSION} templates are offered on any receiver.
     *
     * @param tree parsed source
     * @param access member access whose selector is being completed
     * @param receiver explicit receiver expression of {@code access}
     * @param receiverTypes qualified names of the receiver's type and all of its supertypes, or only the name of its
     *            primitive type
     * @param dotOffset offset of the dot separating the receiver from the selector
     * @return postfix suggestions replacing the receiver, the dot and the selector, or an empty list
     */
    public static List<CompletionItem> completePostfix(
        SyntaxTree tree,
        SyntaxNode access,
        SyntaxNode receiver,
        Set<String> receiverTypes,
        int dotOffset
    ) {
        SyntaxToken first = JavaKeywordCompletion.firstCodeToken(receiver);
        if (first == null)
            return List.of();

        String expression = tree.documentSnapshot().text().substring(first.start(), dotOffset).strip();
        if (expression.isEmpty())
            return List.of();

        SyntaxNode statement = enclosingExpressionStatement(access);
        boolean statementReceiver = statement != null && JavaKeywordCompletion.firstCodeToken(statement) == first;
        return TEMPLATES.stream()
            .filter(template -> template.appliesTo(LiveTemplate.Context.POSTFIX_EXPRESSION)
                || statementReceiver && template.appliesTo(LiveTemplate.Context.POSTFIX_STATEMENT))
            .filter(template -> template.acceptsReceiver(receiverTypes))
            .map(template -> template.postfixCompletion(expression, first.start()))
            .toList();
    }

    private static @Nullable SyntaxNode enclosingExpressionStatement(SyntaxNode node) {
        for (SyntaxNode current = node; current != null; current = current.parent().orElse(null)) {
            if (current.kind().equals(JavaSyntaxKinds.EXPRESSION_STATEMENT))
                return current;
        }

        return null;
    }
}
