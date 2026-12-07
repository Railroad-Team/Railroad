package dev.railroadide.railroad.ide.sst.impl.java;

import dev.railroadide.railroad.ide.completion.CompletionItem;
import dev.railroadide.railroad.ide.completion.CompletionResult;
import dev.railroadide.railroad.ide.completion.LiveTemplate;
import dev.railroadide.railroad.ide.completion.TemplateFunction;
import dev.railroadide.railroad.ide.completion.TemplateFunctions;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxKind;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxNode;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxToken;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxTree;
import dev.railroadide.railroad.utility.NameMatcher;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Supplies live template candidates for the Java positions that a template declares.
 * <p>
 * Besides the {@linkplain TemplateFunctions#standard() standard functions}, variable defaults can call
 * {@code className()}, {@code methodName()} and {@code packageName()}, which describe the expansion's position, and
 * in postfix templates {@code suggestVariableName()} and {@code iterableElementType()}, which describe the receiver.
 */
public final class JavaTemplateCompletion {
    private static final Set<LiveTemplate.Context> STATEMENT_OR_POSTFIX = Set.of(LiveTemplate.Context.STATEMENT,
        LiveTemplate.Context.POSTFIX_STATEMENT);
    private static final Set<SyntaxKind> TYPE_DECLARATIONS = Set.of(JavaSyntaxKinds.CLASS_DECLARATION,
        JavaSyntaxKinds.INTERFACE_DECLARATION, JavaSyntaxKinds.ENUM_DECLARATION, JavaSyntaxKinds.RECORD_DECLARATION);
    private static final Set<SyntaxKind> METHOD_DECLARATIONS = Set.of(JavaSyntaxKinds.METHOD_DECLARATION,
        JavaSyntaxKinds.CONSTRUCTOR_DECLARATION);
    private static final List<LiveTemplate> TEMPLATES = List.of(
        new LiveTemplate("sout", "System.out.println()", "System.out.println($EXPR$);$END$", STATEMENT_OR_POSTFIX,
            null, Map.of()),
        new LiveTemplate("serr", "System.err.println()", "System.err.println($EXPR$);$END$", STATEMENT_OR_POSTFIX,
            null, Map.of()),
        new LiveTemplate("fori", "for (int i = 0; i < ...; i++)",
            "for (int $INDEX$ = 0; $INDEX$ < $EXPR$; $INDEX$++) {\n\t$END$\n}", STATEMENT_OR_POSTFIX, "int",
            Map.of("INDEX", "\"i\"")),
        new LiveTemplate("for", "for (Type item : expr)", "for ($TYPE$ $ITEM$ : $EXPR$) {\n\t$END$\n}",
            Set.of(LiveTemplate.Context.POSTFIX_STATEMENT), "java.lang.Iterable",
            Map.of("TYPE", "iterableElementType()", "ITEM", "\"item\"")),
        new LiveTemplate("var", "var name = expr;", "var $NAME$ = $EXPR$;$END$",
            Set.of(LiveTemplate.Context.POSTFIX_STATEMENT), null, Map.of("NAME", "suggestVariableName()")),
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
        Map<String, TemplateFunction> functions = functions(tree, token, null, null);
        List<CompletionItem> items = TEMPLATES.stream()
            .filter(template -> template.appliesTo(context) && NameMatcher.matches(prefix, template.key()))
            .map(template -> template.completion(functions))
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
     * @param receiverType source form of the receiver's type, such as {@code List<String>}, or {@code null} when it
     *            is unknown
     * @param dotOffset offset of the dot separating the receiver from the selector
     * @return postfix suggestions replacing the receiver, the dot and the selector, or an empty list
     */
    public static List<CompletionItem> completePostfix(
        SyntaxTree tree,
        SyntaxNode access,
        SyntaxNode receiver,
        Set<String> receiverTypes,
        @Nullable String receiverType,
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
        Map<String, TemplateFunction> functions = functions(tree, access, expression, receiverType);
        return TEMPLATES.stream()
            .filter(template -> template.appliesTo(LiveTemplate.Context.POSTFIX_EXPRESSION)
                || statementReceiver && template.appliesTo(LiveTemplate.Context.POSTFIX_STATEMENT))
            .filter(template -> template.acceptsReceiver(receiverTypes))
            .map(template -> template.postfixCompletion(expression, first.start(), functions))
            .toList();
    }

    /**
     * Suggests a local variable name for the value of an expression.
     * <p>
     * A method call is named after the method without a {@code get} or {@code is} prefix, so {@code list.getItems()}
     * suggests {@code items}. Other expressions are named after their type, so a {@code StringBuilder} suggests
     * {@code stringBuilder} and an {@code int} suggests {@code i}.
     *
     * @param expression source text of the expression
     * @param type source form of the expression's type, or {@code null} when it is unknown
     * @return the suggested name, {@code value} when nothing better is known
     */
    public static String suggestVariableName(String expression, @Nullable String type) {
        String method = calledMethodName(expression);
        if (method != null) {
            for (String prefix : List.of("get", "is")) {
                if (method.length() > prefix.length() && method.startsWith(prefix)
                    && Character.isUpperCase(method.charAt(prefix.length())))
                    return TemplateFunctions.decapitalize(method.substring(prefix.length()));
            }

            return method;
        }

        if (type == null)
            return "value";

        String simple = simpleName(rawType(type).replace("[]", ""));
        if (simple.isEmpty() || !Character.isJavaIdentifierStart(simple.charAt(0)))
            return "value";

        return Character.isLowerCase(simple.charAt(0))
            ? simple.substring(0, 1)
            : TemplateFunctions.decapitalize(simple);
    }

    /**
     * Returns the element type of an iterable type written with a single type argument.
     *
     * @param type source form of the iterable type, such as {@code List<String>}
     * @return the element type, or {@code var} when it cannot be determined
     */
    public static String iterableElementType(@Nullable String type) {
        if (type == null)
            return "var";

        int open = type.indexOf('<');
        if (open < 0 || !type.endsWith(">"))
            return "var";

        List<String> arguments = typeArguments(type.substring(open + 1, type.length() - 1));
        if (arguments.size() != 1)
            return "var";

        String argument = arguments.getFirst().strip();
        if (argument.equals("?"))
            return "Object";

        if (argument.startsWith("? extends "))
            return argument.substring("? extends ".length()).strip();

        return argument.startsWith("?") ? "var" : argument;
    }

    /**
     * Returns the functions available to template defaults at a position.
     *
     * @param tree parsed source
     * @param position syntax node at which the template is expanded
     * @param receiver source text of the postfix receiver, or {@code null} outside a postfix expansion
     * @param receiverType source form of the receiver's type, or {@code null} when it is unknown
     * @return the standard functions together with the Java context functions, keyed by name
     */
    public static Map<String, TemplateFunction> functions(
        SyntaxTree tree,
        SyntaxNode position,
        @Nullable String receiver,
        @Nullable String receiverType
    ) {
        Map<String, TemplateFunction> functions = new HashMap<>(TemplateFunctions.standard());
        functions.put("className", _ -> declarationName(position, TYPE_DECLARATIONS));
        functions.put("methodName", _ -> declarationName(position, METHOD_DECLARATIONS));
        functions.put("packageName", _ -> new JavaTypeLookup(() -> {
        }).currentPackageName(tree.root()));
        if (receiver != null) {
            functions.put("suggestVariableName", _ -> suggestVariableName(receiver, receiverType));
            functions.put("iterableElementType", _ -> iterableElementType(receiverType));
        }

        return functions;
    }

    private static String declarationName(SyntaxNode position, Set<SyntaxKind> kinds) {
        for (SyntaxNode current = position; current != null; current = current.parent().orElse(null)) {
            if (!kinds.contains(current.kind()))
                continue;

            for (SyntaxNode child : current.children()) {
                if (child instanceof SyntaxToken token
                    && token.kind().equals(JavaSyntaxKinds.tokenKind(JavaTokenType.IDENTIFIER)))
                    return token.text();
            }
        }

        return "";
    }

    private static @Nullable String calledMethodName(String expression) {
        if (!expression.endsWith(")"))
            return null;

        int depth = 0;
        int open = -1;
        for (int index = expression.length() - 1; index >= 0; index--) {
            char current = expression.charAt(index);
            if (current == ')') {
                depth++;
            } else if (current == '(' && --depth == 0) {
                open = index;
                break;
            }
        }

        int end = open;
        while (end > 0 && Character.isWhitespace(expression.charAt(end - 1))) {
            end--;
        }

        int start = end;
        while (start > 0 && Character.isJavaIdentifierPart(expression.charAt(start - 1))) {
            start--;
        }

        if (start == end || !Character.isJavaIdentifierStart(expression.charAt(start)))
            return null;

        String name = expression.substring(start, end);
        return name.equals("new") || start > 0 && expression.substring(0, start).strip().endsWith("new") ? null : name;
    }

    private static String rawType(String type) {
        int open = type.indexOf('<');
        return (open < 0 ? type : type.substring(0, open)).strip();
    }

    private static String simpleName(String type) {
        return type.substring(type.lastIndexOf('.') + 1);
    }

    private static List<String> typeArguments(String arguments) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int index = 0; index < arguments.length(); index++) {
            char current = arguments.charAt(index);
            if (current == '<') {
                depth++;
            } else if (current == '>') {
                depth--;
            } else if (current == ',' && depth == 0) {
                result.add(arguments.substring(start, index));
                start = index + 1;
            }
        }

        result.add(arguments.substring(start));
        return result;
    }

    private static @Nullable SyntaxNode enclosingExpressionStatement(SyntaxNode node) {
        for (SyntaxNode current = node; current != null; current = current.parent().orElse(null)) {
            if (current.kind().equals(JavaSyntaxKinds.EXPRESSION_STATEMENT))
                return current;
        }

        return null;
    }
}
