package dev.railroadide.railroad.ide.sst.impl.java;

import dev.railroadide.railroad.ide.completion.CompletionItem;
import dev.railroadide.railroad.ide.completion.CompletionResult;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxKind;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxNode;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxToken;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxTree;
import dev.railroadide.railroad.utility.NameMatcher;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Supplies keyword candidates for the syntactic position of a Java completion prefix.
 */
public final class JavaKeywordCompletion {
    private static final List<String> DECLARATIONS = List.of(
        "abstract", "class", "enum", "final", "import", "interface", "package", "public", "record", "sealed");
    private static final List<String> MEMBERS = List.of(
        "abstract", "boolean", "byte", "char", "class", "double", "enum", "final", "float", "int", "interface",
        "long", "native", "private", "protected", "public", "record", "short", "static", "synchronized",
        "transient", "void", "volatile");
    private static final List<String> STATEMENTS = List.of(
        "assert", "boolean", "byte", "char", "class", "do", "double", "final", "float", "for", "if", "int",
        "long", "new", "return", "short", "switch", "synchronized", "throw", "try", "var", "while");
    private static final List<String> EXPRESSIONS = List.of("false", "new", "null", "super", "switch", "this", "true");
    private static final List<String> LOCAL_TYPES = List.of(
        "boolean", "byte", "char", "double", "float", "int", "long", "short", "var");
    private static final Set<String> MODIFIERS = Set.of(
        "abstract", "default", "final", "native", "non-sealed", "private", "protected", "public", "sealed", "static",
        "strictfp", "synchronized", "transient", "volatile");
    private static final Set<SyntaxKind> LOOPS = Set.of(
        JavaSyntaxKinds.WHILE_STATEMENT, JavaSyntaxKinds.DO_WHILE_STATEMENT, JavaSyntaxKinds.FOR_STATEMENT,
        JavaSyntaxKinds.BASIC_FOR_STATEMENT, JavaSyntaxKinds.ENHANCED_FOR_STATEMENT);
    private static final Set<SyntaxKind> SWITCHES = Set.of(
        JavaSyntaxKinds.SWITCH_STATEMENT, JavaSyntaxKinds.SWITCH_EXPRESSION);
    private static final Set<SyntaxKind> BODY_BOUNDARIES = Set.of(
        JavaSyntaxKinds.METHOD_DECLARATION, JavaSyntaxKinds.CONSTRUCTOR_DECLARATION,
        JavaSyntaxKinds.LAMBDA_EXPRESSION, JavaSyntaxKinds.CLASS_BODY, JavaSyntaxKinds.ANONYMOUS_CLASS_BODY);
    private static final Set<SyntaxKind> TYPE_BODIES = Set.of(
        JavaSyntaxKinds.CLASS_BODY, JavaSyntaxKinds.INTERFACE_BODY, JavaSyntaxKinds.ENUM_BODY,
        JavaSyntaxKinds.RECORD_BODY, JavaSyntaxKinds.ANNOTATION_TYPE_BODY, JavaSyntaxKinds.ANONYMOUS_CLASS_BODY);
    private static final Set<SyntaxKind> CONTROL_BODIES = Set.of(
        JavaSyntaxKinds.IF_STATEMENT, JavaSyntaxKinds.WHILE_STATEMENT, JavaSyntaxKinds.DO_WHILE_STATEMENT,
        JavaSyntaxKinds.FOR_STATEMENT, JavaSyntaxKinds.LABELED_STATEMENT);

    private JavaKeywordCompletion() {
    }

    /**
     * Completes a keyword alongside the other names at a typed prefix.
     *
     * @param tree parsed source
     * @param node syntax node at the trigger offset
     * @param triggerAt offset of the triggering character
     * @return keyword suggestions, or {@code null} when there are none
     */
    public static @Nullable CompletionResult complete(SyntaxTree tree, @Nullable SyntaxNode node, int triggerAt) {
        SyntaxToken token = unqualifiedNameToken(tree, node, triggerAt);
        if (token == null)
            return null;

        String prefix = tree.documentSnapshot().text().substring(token.start(), triggerAt + 1);
        List<CompletionItem> items = candidates(tree, token).stream()
            .filter(word -> !word.equals(token.text()) && NameMatcher.matches(prefix, word))
            .map(CompletionItem::keyword)
            .toList();
        return items.isEmpty() ? null : new CompletionResult(token.start(), items);
    }

    /**
     * Finds the unqualified identifier being typed at a completion trigger.
     *
     * @param tree parsed source
     * @param node syntax node at the trigger offset
     * @param triggerAt offset of the triggering character
     * @return the identifier token, or {@code null} inside trivia, after a qualifier or for a non-identifier prefix
     */
    public static @Nullable SyntaxToken unqualifiedNameToken(
        SyntaxTree tree,
        @Nullable SyntaxNode node,
        int triggerAt
    ) {
        if (!(node instanceof SyntaxToken token) || JavaSemanticAnalyzer.isTriviaToken(token))
            return null;

        String text = tree.documentSnapshot().text();
        String prefix = text.substring(token.start(), triggerAt + 1);
        if (prefix.isEmpty() || !Character.isJavaIdentifierStart(prefix.codePointAt(0))
            || !prefix.codePoints().allMatch(Character::isJavaIdentifierPart) || afterQualifier(text, token.start()))
            return null;

        return token;
    }

    /**
     * Returns whether a token begins a statement, where statement keywords are valid.
     *
     * @param token identifier token returned by {@link #unqualifiedNameToken}
     * @return whether the token is the first token of a statement
     */
    public static boolean isStatementStart(SyntaxToken token) {
        return keywordsAt(token) == STATEMENTS;
    }

    /**
     * Returns whether a token begins a member declaration in a type body, where member keywords are valid.
     *
     * @param token identifier token returned by {@link #unqualifiedNameToken}
     * @return whether the token is the first token of a member declaration
     */
    public static boolean isMemberStart(SyntaxToken token) {
        return keywordsAt(token) == MEMBERS;
    }

    private static List<String> keywordsAt(SyntaxToken token) {
        SyntaxNode usage = token.parent().orElse(null);
        boolean expression = usage != null && usage.kind().equals(JavaSyntaxKinds.NAME_EXPRESSION);
        if (expression && JavaSemanticAnalyzer.isSelectorNameExpression(usage))
            return List.of();

        for (SyntaxNode child = token,
            parent = usage; parent != null; child = parent, parent = parent.parent().orElse(null)) {
            SyntaxKind kind = parent.kind();
            if (kind.equals(JavaSyntaxKinds.BLOCK))
                return firstCodeToken(child) == token ? STATEMENTS : expression ? EXPRESSIONS : List.of();

            if (kind.equals(JavaSyntaxKinds.COMPILATION_UNIT))
                return firstCodeToken(child) == token ? DECLARATIONS : List.of();

            if (TYPE_BODIES.contains(kind))
                return firstCodeToken(child) == token ? MEMBERS : expression ? EXPRESSIONS : List.of();

            if (CONTROL_BODIES.contains(kind) && child.kind().equals(JavaSyntaxKinds.EXPRESSION_STATEMENT)
                && firstCodeToken(child) == token)
                return STATEMENTS;

            if ((SWITCHES.contains(kind) || kind.equals(JavaSyntaxKinds.SWITCH_RULE))
                && !child.kind().equals(JavaSyntaxKinds.PARENTHESIZED_EXPRESSION)
                && !child.kind().equals(JavaSyntaxKinds.SWITCH_LABEL) && firstCodeToken(child) == token)
                return STATEMENTS;
        }

        return List.of();
    }

    private static Collection<String> candidates(SyntaxTree tree, SyntaxToken token) {
        SyntaxToken previous = previousCodeToken(tree.root(), token.start());
        List<String> clause = clauseKeywords(token, previous);
        if (clause != null)
            return clause;

        List<String> base = keywordsAt(token);
        Set<String> words = new LinkedHashSet<>(base.isEmpty() ? afterModifiers(token) : base);
        if (base == STATEMENTS) {
            words.addAll(followingStatementKeywords(previous));
            words.addAll(enclosingStatementKeywords(token));
        }

        if (previous != null && endsExpression(previous)) {
            words.add("instanceof");
        }

        return words;
    }

    /**
     * Completes the keywords that may follow a declaration header or an import keyword, where nothing else fits.
     */
    private static @Nullable List<String> clauseKeywords(SyntaxToken token, @Nullable SyntaxToken previous) {
        if (previous == null)
            return null;

        SyntaxNode previousParent = previous.parent().orElse(null);
        if (previous.text().equals("import") && token.parent().map(SyntaxNode::kind)
            .filter(JavaSyntaxKinds.IMPORT_TARGET::equals).isPresent())
            return List.of("static");

        if (previous.text().equals(")") && previousParent != null
            && previousParent.kind().equals(JavaSyntaxKinds.PARAMETER_LIST)
            && previousParent.parent().map(SyntaxNode::kind)
                .filter(kind -> kind.equals(JavaSyntaxKinds.METHOD_DECLARATION)
                    || kind.equals(JavaSyntaxKinds.CONSTRUCTOR_DECLARATION))
                .isPresent())
            return List.of("throws");

        SyntaxNode declaration = typeDeclarationHeader(previous);
        if (declaration == null)
            return null;

        boolean extended = directChildOfKind(declaration, JavaSyntaxKinds.EXTENDS_CLAUSE);
        boolean implemented = directChildOfKind(declaration, JavaSyntaxKinds.IMPLEMENTS_CLAUSE);
        List<String> words = new ArrayList<>();
        switch (declarationKeyword(declaration)) {
            case "class" -> {
                if (!extended && !implemented) {
                    words.add("extends");
                }

                if (!implemented) {
                    words.add("implements");
                }

                words.add("permits");
            }

            case "interface" -> {
                if (!extended) {
                    words.add("extends");
                }

                words.add("permits");
            }

            case "enum", "record" -> {
                if (!implemented) {
                    words.add("implements");
                }
            }

            default -> {
                return null;
            }
        }

        return words;
    }

    /**
     * Finds the type declaration whose header ends with a token, so that a clause keyword may follow it.
     */
    private static @Nullable SyntaxNode typeDeclarationHeader(SyntaxToken previous) {
        for (SyntaxNode node = previous.parent().orElse(null); node != null; node = node.parent().orElse(null)) {
            if (TYPE_BODIES.contains(node.kind()) || node.kind().equals(JavaSyntaxKinds.BLOCK))
                return null;

            if (!declarationKeyword(node).isEmpty())
                return node;
        }

        return null;
    }

    private static String declarationKeyword(SyntaxNode declaration) {
        for (SyntaxNode child : declaration.children()) {
            if (child instanceof SyntaxToken token
                && Set.of("class", "interface", "enum", "record").contains(token.text()))
                return token.text();
        }

        return "";
    }

    private static boolean directChildOfKind(SyntaxNode node, SyntaxKind kind) {
        return node.children().stream().anyMatch(child -> child.kind().equals(kind) && child.width() > 0);
    }

    /**
     * Continues a declaration whose earlier tokens are only modifiers and annotations, such as {@code public st}.
     */
    private static List<String> afterModifiers(SyntaxToken token) {
        SyntaxNode declaration = token.parent().orElse(null);
        while (declaration != null && declaration.kind().equals(JavaSyntaxKinds.TYPE_REFERENCE)) {
            declaration = declaration.parent().orElse(null);
        }

        SyntaxNode container = declaration == null ? null : declaration.parent().orElse(null);
        if (container == null || firstCodeToken(declaration) == token)
            return List.of();

        Set<String> present = new HashSet<>();
        if (!onlyModifiersBefore(declaration, token, present))
            return List.of();

        List<String> words;
        if (TYPE_BODIES.contains(container.kind())) {
            words = MEMBERS;
        } else if (container.kind().equals(JavaSyntaxKinds.COMPILATION_UNIT)) {
            words = DECLARATIONS.stream().filter(word -> !word.equals("import") && !word.equals("package")).toList();
        } else if (container.kind().equals(JavaSyntaxKinds.BLOCK)) {
            words = new ArrayList<>(LOCAL_TYPES);
            words.addAll(List.of("class", "interface", "record"));
        } else
            return List.of();

        return words.stream().filter(word -> !present.contains(word)).toList();
    }

    private static boolean onlyModifiersBefore(SyntaxNode node, SyntaxToken token, Set<String> present) {
        for (SyntaxNode child : node.children()) {
            if (child.start() >= token.start())
                return true;

            if (child.kind().equals(JavaSyntaxKinds.ANNOTATION) || child.width() == 0)
                continue;

            if (child instanceof SyntaxToken modifier) {
                if (JavaSemanticAnalyzer.isTriviaToken(modifier))
                    continue;

                if (!MODIFIERS.contains(modifier.text()))
                    return false;

                present.add(modifier.text());
            } else if (!onlyModifiersBefore(child, token, present))
                return false;

        }

        return true;
    }

    /**
     * Offers the keywords that continue the statement just before a new one, such as {@code else} after an if.
     */
    private static List<String> followingStatementKeywords(@Nullable SyntaxToken previous) {
        if (previous == null)
            return List.of();

        List<String> words = new ArrayList<>();
        for (SyntaxNode node = previous.parent().orElse(null); node != null
            && lastCodeToken(node) == previous; node = node.parent().orElse(null)) {
            SyntaxKind kind = node.kind();
            if (kind.equals(JavaSyntaxKinds.IF_STATEMENT) && !hasToken(node, JavaTokenType.ELSE_KEYWORD)) {
                words.add("else");
            } else if ((kind.equals(JavaSyntaxKinds.TRY_STATEMENT) || kind.equals(JavaSyntaxKinds.CATCH_CLAUSE))
                && !(kind.equals(JavaSyntaxKinds.TRY_STATEMENT)
                    && directChildOfKind(node, JavaSyntaxKinds.FINALLY_CLAUSE))) {
                words.add("catch");
                words.add("finally");
            }
        }

        return words;
    }

    private static boolean hasToken(SyntaxNode node, JavaTokenType type) {
        SyntaxKind kind = JavaSyntaxKinds.tokenKind(type);
        return node.children().stream().anyMatch(child -> child.kind().equals(kind));
    }

    /**
     * Offers jump and switch keywords that are valid only inside an enclosing loop or switch.
     */
    private static List<String> enclosingStatementKeywords(SyntaxToken token) {
        List<String> words = new ArrayList<>();
        boolean nearestIsSwitch = false;
        boolean nearestFound = false;
        for (SyntaxNode node = token.parent().orElse(null); node != null
            && !BODY_BOUNDARIES.contains(node.kind()); node = node.parent().orElse(null)) {
            SyntaxKind kind = node.kind();
            boolean colonRule = kind.equals(JavaSyntaxKinds.SWITCH_RULE) && hasToken(node, JavaTokenType.COLON);
            if (!nearestFound && (kind.equals(JavaSyntaxKinds.BLOCK) || SWITCHES.contains(kind)
                || kind.equals(JavaSyntaxKinds.SWITCH_RULE))) {
                nearestFound = true;
                nearestIsSwitch = SWITCHES.contains(kind) || colonRule;
            }

            if (LOOPS.contains(kind)) {
                addAbsent(words, "break");
                addAbsent(words, "continue");
            } else if (SWITCHES.contains(kind)) {
                addAbsent(words, kind.equals(JavaSyntaxKinds.SWITCH_EXPRESSION) ? "yield" : "break");
            }
        }

        if (nearestIsSwitch) {
            words.add("case");
            words.add("default");
        }

        return words;
    }

    private static void addAbsent(List<String> words, String word) {
        if (!words.contains(word)) {
            words.add(word);
        }
    }

    /**
     * Returns whether a token closes an expression that an operator keyword could continue, such as {@code value}
     * before {@code instanceof}, excluding the parenthesized condition of a statement.
     */
    private static boolean endsExpression(SyntaxToken previous) {
        for (SyntaxNode node = previous.parent().orElse(null); node != null
            && lastCodeToken(node) == previous; node = node.parent().orElse(null)) {
            String id = node.kind().id();
            if (node.kind().equals(JavaSyntaxKinds.PARENTHESIZED_EXPRESSION) && node.parent()
                .map(parent -> !parent.kind().id().endsWith("_EXPRESSION")).orElse(true))
                return false;

            if (id.endsWith("_EXPRESSION") && !node.kind().equals(JavaSyntaxKinds.LAMBDA_EXPRESSION))
                return true;
        }

        return false;
    }

    private static @Nullable SyntaxToken lastCodeToken(SyntaxNode node) {
        if (node instanceof SyntaxToken token)
            return node.width() == 0 || JavaSemanticAnalyzer.isTriviaToken(token) ? null : token;

        List<SyntaxNode> children = node.children();
        for (int index = children.size() - 1; index >= 0; index--) {
            SyntaxToken token = lastCodeToken(children.get(index));
            if (token != null)
                return token;
        }

        return null;
    }

    private static @Nullable SyntaxToken previousCodeToken(SyntaxNode node, int offset) {
        List<SyntaxNode> children = node.children();
        for (int index = children.size() - 1; index >= 0; index--) {
            SyntaxNode child = children.get(index);
            if (child.start() >= offset || child.width() == 0)
                continue;

            if (child instanceof SyntaxToken token) {
                if (!JavaSemanticAnalyzer.isTriviaToken(token) && token.end() <= offset)
                    return token;

                continue;
            }

            SyntaxToken found = previousCodeToken(child, offset);
            if (found != null)
                return found;
        }

        return null;
    }

    private static boolean afterQualifier(String text, int start) {
        int previous = start - 1;
        while (previous >= 0 && Character.isWhitespace(text.charAt(previous))) {
            previous--;
        }

        return previous >= 0 && (text.charAt(previous) == '.' || text.charAt(previous) == '@'
            || text.charAt(previous) == ':' && previous > 0 && text.charAt(previous - 1) == ':');
    }

    /**
     * Finds the first token of a node that is not trivia.
     *
     * @param node node to search
     * @return the first code token, or {@code null} when the node has none
     */
    public static @Nullable SyntaxToken firstCodeToken(SyntaxNode node) {
        if (node.width() == 0)
            return null;

        if (node instanceof SyntaxToken token)
            return JavaSemanticAnalyzer.isTriviaToken(token) ? null : token;

        for (SyntaxNode child : node.children()) {
            SyntaxToken token = firstCodeToken(child);
            if (token != null)
                return token;
        }

        return null;
    }
}
