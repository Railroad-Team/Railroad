package dev.railroadide.railroad.ide.sst.impl.java;

import dev.railroadide.railroad.ide.diagnostics.EditorDiagnostic.TextEditorDiagnostic;
import dev.railroadide.railroad.ide.diagnostics.rules.java.JavaSemanticRules;
import dev.railroadide.railroad.ide.language.impl.index.JavaWorkspaceAnalysis;
import dev.railroadide.railroad.ide.sst.document.api.TextDocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.TextRange;
import dev.railroadide.railroad.ide.sst.edit.api.WorkspaceEdit;
import dev.railroadide.railroad.ide.sst.java.api.JavaSymbolKind;
import dev.railroadide.railroad.ide.sst.java.api.JavaTypes;
import dev.railroadide.railroad.ide.sst.project.JavaProjectSemanticIndex;
import dev.railroadide.railroad.ide.sst.project.JavaSymbolIndex;
import dev.railroadide.railroad.ide.sst.provider.api.CodeAction;
import dev.railroadide.railroad.ide.sst.provider.api.CodeActionRequest;
import dev.railroadide.railroad.ide.sst.request.api.FeatureRequestContext;
import dev.railroadide.railroad.ide.sst.semantic.api.Type;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxNode;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxToken;
import dev.railroadide.railroad.ide.sst.syntax.api.SyntaxTree;
import dev.railroadide.railroad.plugin.spi.editor.TextReplacement;
import dev.railroadide.railroad.plugin.spi.inspection.JavaRuleContext;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Java quick fixes for imports, missing inherited method implementations, and assignment casts.
 * <p>
 * Fixes are verified against the captured document and workspace, never derived from diagnostics alone. An import
 * is added only when the name provably resolves to no type in the file, and exactly one accessible top-level type
 * of that name exists in the captured workspace; when several accessible ones exist, an unavailable action names them
 * instead. Inaccessible types are named only when no accessible type exists.
 * Types in JDK packages that no system module exports to all code are not candidates, since no source file can
 * refer to them. Edits are computed only on resolution.
 */
public final class JavaCodeActions {
    /**
     * Diagnostic code of an unused import.
     */
    public static final String UNUSED_IMPORT = "SEM_UNUSED_IMPORT";
    /**
     * Diagnostic code of a repeated import.
     */
    public static final String DUPLICATE_IMPORT = "SEM_DUPLICATE_IMPORT";
    private static final Set<String> UNRESOLVED_CODES = Set.of("SEM_UNRESOLVED_TYPE", "SEM_UNRESOLVED_NAME");
    private static final String ADD_IMPORT = "java:add-import:";
    private static final String REMOVE_UNUSED = "java:remove-unused-import:";
    private static final String REMOVE_DUPLICATE = "java:remove-duplicate-import:";
    private static final String IMPLEMENT_METHODS = "java:implement-methods:";
    private static final String ADD_CAST = "java:add-cast:";
    private static final String CREATE_CONSTRUCTOR = "java:create-constructor:";
    private static final Set<String> NUMERIC_PRIMITIVES = Set.of("byte", "short", "char", "int", "long", "float",
        "double");
    private static final String IDENTIFIER = "JAVA_TOKEN_IDENTIFIER";
    private static final String TYPE_REFERENCE = "JAVA_TYPE_REFERENCE";
    private static final String NAME_EXPRESSION = "JAVA_NAME_EXPRESSION";
    private static final String QUALIFIED_NAME = "JAVA_QUALIFIED_NAME";
    private static final String ANNOTATION = "JAVA_ANNOTATION";
    private static final Set<String> SKIPPED_DECLARATIONS = Set.of("JAVA_PACKAGE_DECLARATION",
        "JAVA_IMPORT_DECLARATION");
    private static final Set<String> INHERITING = Set.of("JAVA_EXTENDS_CLAUSE", "JAVA_IMPLEMENTS_CLAUSE",
        "JAVA_ANONYMOUS_CLASS_BODY", "JAVA_ENUM_DECLARATION", "JAVA_RECORD_DECLARATION");
    private static final Set<JavaSymbolKind> TYPE_KINDS = EnumSet.of(JavaSymbolKind.CLASS, JavaSymbolKind.INTERFACE,
        JavaSymbolKind.ENUM, JavaSymbolKind.RECORD, JavaSymbolKind.ANNOTATION);
    private static final int LISTED_CANDIDATES = 4;

    private final FeatureRequestContext context;
    private final Function<FeatureRequestContext, JavaWorkspaceAnalysis> capture;
    private final @Nullable TextDocumentSnapshot snapshot;
    private @Nullable SyntaxTree tree;
    private @Nullable Names names;
    private @Nullable JavaSymbolIndex symbols;
    private @Nullable JavaRuleContext resolution;

    /**
     * Binds the engine to one captured request.
     *
     * @param context captured document and workspace
     * @param capture Java analysis of a captured workspace, used to look up types
     */
    public JavaCodeActions(
        FeatureRequestContext context,
        Function<FeatureRequestContext, JavaWorkspaceAnalysis> capture
    ) {
        this.context = Objects.requireNonNull(context, "context");
        this.capture = Objects.requireNonNull(capture, "capture");
        this.snapshot = context.documentSnapshot() instanceof TextDocumentSnapshot text
            && "java".equals(text.languageId()) ? text : null;
    }

    /**
     * Discovers the quick fixes touching the requested range or its diagnostics.
     *
     * @param request caret or selection and nearby diagnostics
     * @return deferred and unavailable actions, preferred fixes first
     */
    public List<CodeAction> discover(CodeActionRequest request) {
        Objects.requireNonNull(request, "request");
        if (snapshot == null)
            return List.of();

        List<TextEditorDiagnostic> diagnostics = currentDiagnostics(request.diagnostics());
        List<CodeAction> actions = new ArrayList<>();
        discoverImportRemovals(request, diagnostics, actions);
        discoverMissingImports(request, diagnostics, actions);
        for (TextEditorDiagnostic diagnostic : diagnostics) {
            if (!JavaSemanticRules.INCOMPATIBLE_ASSIGNMENT.id().equals(diagnostic.code()))
                continue;

            CastFix fix = assignmentCast(diagnostic.location().range());
            if (fix != null) {
                actions.add(CodeAction.deferred("Cast to " + fix.type(), ADD_CAST + diagnostic.location().range().start)
                    .withDiagnostics(List.of(diagnostic)));
            }
        }

        discoverImplementations(root(), request, diagnostics.stream()
            .filter(diagnostic -> JavaSemanticRules.MISSING_METHOD_IMPLEMENTATIONS.id().equals(diagnostic.code()))
            .toList(), actions);
        discoverSuperConstructors(root(), request, diagnostics.stream()
            .filter(diagnostic -> JavaSemanticRules.NO_DEFAULT_SUPER_CONSTRUCTOR.id().equals(diagnostic.code()))
            .toList(), actions);
        context.checkActive();
        return actions.stream().sorted(Comparator.comparing(action -> !action.preferred())).toList();
    }

    /**
     * Verifies a deferred action again and computes its edit.
     *
     * @param action action returned by {@link #discover} for the same document revision
     * @return the action with its edit, or the action marked unavailable when it no longer applies
     */
    public CodeAction resolve(CodeAction action) {
        Objects.requireNonNull(action, "action");
        String data = action.data();
        if (!action.available() || action.isResolved())
            return action;

        if (snapshot == null || data == null)
            return action.asUnavailable("Unsupported action");

        if (data.startsWith(REMOVE_UNUSED))
            return resolveRemoval(action, data.substring(REMOVE_UNUSED.length()),
                JavaImports.unusedImports(root(), context::checkActive), "The import is used");

        if (data.startsWith(REMOVE_DUPLICATE))
            return resolveRemoval(action, data.substring(REMOVE_DUPLICATE.length()),
                JavaImports.duplicateImports(root()), "The import is no longer repeated");

        if (data.startsWith(ADD_IMPORT))
            return resolveAddition(action, data.substring(ADD_IMPORT.length()));

        if (data.startsWith(IMPLEMENT_METHODS))
            return resolveImplementation(action, data.substring(IMPLEMENT_METHODS.length()));

        if (data.startsWith(CREATE_CONSTRUCTOR))
            return resolveSuperConstructor(action, data.substring(CREATE_CONSTRUCTOR.length()));

        if (data.startsWith(ADD_CAST)) {
            for (TextEditorDiagnostic diagnostic : currentDiagnostics(action.diagnostics())) {
                TextRange range = diagnostic.location().range();
                if (!JavaSemanticRules.INCOMPATIBLE_ASSIGNMENT.id().equals(diagnostic.code())
                    || !data.equals(ADD_CAST + range.start))
                    continue;

                CastFix fix = assignmentCast(range);
                if (fix != null)
                    return action.withEdit(WorkspaceEdit.builder(action.title()).replace(snapshot, fix.edit()).build());
            }

            return action.asUnavailable("The assignment no longer needs this cast");
        }

        return action.asUnavailable("Unsupported action");
    }

    private @Nullable CastFix assignmentCast(TextRange range) {
        SyntaxNode site = assignmentAt(root(), range);
        if (site == null)
            return null;

        JavaRuleContext rules = resolution();
        SyntaxNode value;
        Type target;
        if (site.kind().equals(JavaSyntaxKinds.VARIABLE_DECLARATOR)) {
            value = rules.firstDirectExpressionChild(site);
            target = rules.declaredTypeOfVariable(site);
        } else {
            List<SyntaxNode> operands = rules.directExpressionChildren(site);
            if (operands.size() != 2 || !rules.hasOperatorToken(site, JavaTokenType.EQUALS))
                return null;

            value = operands.getLast();
            target = rules.inferredType(operands.getFirst()).orElse(null);
        }

        if (value == null || target == null)
            return null;

        SyntaxNode unwrapped = rules.unwrapTransparentExpression(value);
        Type source = unwrapped == null ? null : rules.inferredType(unwrapped).orElse(null);
        if (source == null || rules.isAssignable(target, source, site))
            return null;

        String castType = castType(rules, target, source, site);
        SyntaxToken first = expressionEdge(value, false);
        SyntaxToken last = expressionEdge(value, true);
        if (castType == null || first == null || last == null)
            return null;

        var expression = new TextRange(first.start(), last.end());
        String operand = snapshot.text().substring(expression.start, expression.end);
        String grouped = switch (value.kind().id()) {
            case "JAVA_NAME_EXPRESSION", "JAVA_LITERAL_EXPRESSION", "JAVA_PARENTHESIZED_EXPRESSION",
                "JAVA_FIELD_ACCESS_EXPRESSION", "JAVA_METHOD_INVOCATION_EXPRESSION",
                "JAVA_ARRAY_ACCESS_EXPRESSION", "JAVA_CLASS_INSTANCE_CREATION_EXPRESSION" -> operand;
            default -> "(" + operand + ")";
        };

        return new CastFix(castType, new TextReplacement(expression, "(" + castType + ") " + grouped));
    }

    private static @Nullable String castType(JavaRuleContext rules, Type target, Type source, SyntaxNode site) {
        if (target.kind() == JavaTypes.Kind.PRIMITIVE && source.kind() == JavaTypes.Kind.PRIMITIVE)
            return NUMERIC_PRIMITIVES.contains(target.displayName())
                && NUMERIC_PRIMITIVES.contains(source.displayName())
                    ? target.displayName()
                    : null;

        if (!(target instanceof JavaTypes.DeclaredType destination) || !destination.typeArguments().isEmpty()
            || !(source instanceof JavaTypes.DeclaredType origin) || !origin.typeArguments().isEmpty())
            return null;

        String from = rules.resolveQualifiedTypeName(origin.displayName(), site);
        String to = rules.resolveQualifiedTypeName(destination.displayName(), site);
        if (from == null || to == null || from.equals(to) || !rules.isTypeHierarchyKnown(to)
            || !rules.isTypeHierarchyKnown(from) || !rules.isSubtype(to, from) || !rules.isTypeAccessible(to, site))
            return null;

        String simple = rules.simpleTypeName(to);
        return to.equals(rules.resolveQualifiedTypeName(simple, site)) ? simple : to.replace('$', '.');
    }

    private @Nullable SyntaxNode assignmentAt(SyntaxNode node, TextRange range) {
        context.checkActive();
        if (node.start() > range.start || node.end() < range.end)
            return null;

        if (node.start() == range.start && node.end() == range.end
            && (node.kind().equals(JavaSyntaxKinds.VARIABLE_DECLARATOR)
                || node.kind().equals(JavaSyntaxKinds.ASSIGNMENT_EXPRESSION)))
            return node;

        for (SyntaxNode child : node.children()) {
            SyntaxNode site = assignmentAt(child, range);
            if (site != null)
                return site;
        }

        return null;
    }

    private static @Nullable SyntaxToken expressionEdge(SyntaxNode node, boolean fromEnd) {
        if (node.width() == 0)
            return null;

        if (node instanceof SyntaxToken token)
            return JavaSemanticAnalyzer.isTriviaToken(token) ? null : token;

        for (SyntaxNode child : fromEnd ? node.children().reversed() : node.children()) {
            SyntaxToken edge = expressionEdge(child, fromEnd);
            if (edge != null)
                return edge;
        }

        return null;
    }

    private record CastFix(String type, TextReplacement edit) {
    }

    private void discoverImplementations(
        SyntaxNode node,
        CodeActionRequest request,
        List<TextEditorDiagnostic> diagnostics,
        List<CodeAction> actions
    ) {
        context.checkActive();
        if (!request.touches(node.start(), node.end()) && diagnostics.stream()
            .noneMatch(diagnostic -> within(diagnostic, node.start(), node.end())))
            return;

        SyntaxNode body = JavaMethodOverrides.implementationBody(node);
        if (body != null) {
            List<TextEditorDiagnostic> fixed = diagnostics.stream()
                .filter(diagnostic -> within(diagnostic, node.start(), body.start()))
                .toList();
            if ((request.touches(node.start(), body.start()) || !fixed.isEmpty())
                && JavaMethodOverrides.missingImplementation(tree(), node, symbols(), context::checkActive) != null) {
                actions.add(CodeAction.deferred("Implement missing methods", IMPLEMENT_METHODS + body.start())
                    .withDiagnostics(fixed).asPreferred());
            }
        }

        for (SyntaxNode child : node.children()) {
            if (!(child instanceof SyntaxToken)) {
                discoverImplementations(child, request, diagnostics, actions);
            }
        }
    }

    private void discoverSuperConstructors(
        SyntaxNode node,
        CodeActionRequest request,
        List<TextEditorDiagnostic> diagnostics,
        List<CodeAction> actions
    ) {
        context.checkActive();
        if (!request.touches(node.start(), node.end()) && diagnostics.stream()
            .noneMatch(diagnostic -> within(diagnostic, node.start(), node.end())))
            return;

        SyntaxNode body = JavaSyntaxKinds.CLASS_DECLARATION.equals(node.kind())
            ? JavaSemanticAnalyzer.directChild(node, JavaSyntaxKinds.CLASS_BODY.id())
            : null;
        if (body != null) {
            List<TextEditorDiagnostic> fixed = diagnostics.stream()
                .filter(diagnostic -> within(diagnostic, node.start(), body.start()))
                .toList();
            JavaMethodOverrides.SuperConstructors constructors = request.touches(node.start(), body.start())
                || !fixed.isEmpty()
                    ? JavaMethodOverrides.missingSuperConstructor(tree(), node, symbols(), context::checkActive)
                    : null;
            if (constructors != null) {
                List<String> signatures = constructors.signatures();
                for (int index = 0; index < signatures.size(); index++) {
                    String title = signatures.size() == 1
                        ? "Create constructor matching super"
                        : "Create constructor matching super '" + signatures.get(index) + "'";
                    CodeAction action = CodeAction.deferred(title, CREATE_CONSTRUCTOR + body.start() + ":" + index)
                        .withDiagnostics(fixed);
                    actions.add(index == 0 ? action.asPreferred() : action);
                }
            }
        }

        for (SyntaxNode child : node.children()) {
            if (!(child instanceof SyntaxToken)) {
                discoverSuperConstructors(child, request, diagnostics, actions);
            }
        }
    }

    private CodeAction resolveSuperConstructor(CodeAction action, String data) {
        int separator = data.indexOf(':');
        int start;
        int index;
        try {
            start = Integer.parseInt(data.substring(0, Math.max(0, separator)));
            index = Integer.parseInt(data.substring(separator + 1));
        } catch (NumberFormatException exception) {
            return action.asUnavailable("Unsupported action");
        }

        SyntaxNode target = classWithBodyAt(root(), start);
        if (target == null)
            return action.asUnavailable("The class declaration is no longer available");

        var constructors = JavaMethodOverrides.missingSuperConstructor(tree(), target, symbols(),
            context::checkActive);
        if (constructors == null || index < 0 || index >= constructors.signatures().size())
            return action.asUnavailable("The class no longer needs this constructor");

        SyntaxNode body = Objects.requireNonNull(JavaSemanticAnalyzer.directChild(target,
            JavaSyntaxKinds.CLASS_BODY.id()));
        JavaMethodOverrides.Stubs stubs = constructors.generate(index);
        String newline = snapshot.text().contains("\r\n") ? "\r\n" : "\n";
        List<TextReplacement> replacements = new ArrayList<>();
        stubs.imports().forEach(insertion -> replacements.add(insertAt(insertion.offset(),
            insertion.text().replace("\n", newline))));
        insertMethods(target, body, stubs.declarations(), newline, replacements);
        return action.withEdit(WorkspaceEdit.builder(action.title())
            .replace(snapshot, replacements.toArray(TextReplacement[]::new))
            .build());
    }

    private @Nullable SyntaxNode classWithBodyAt(SyntaxNode node, int start) {
        context.checkActive();
        if (start < node.start() || start >= node.end())
            return null;

        if (JavaSyntaxKinds.CLASS_DECLARATION.equals(node.kind())) {
            SyntaxNode body = JavaSemanticAnalyzer.directChild(node, JavaSyntaxKinds.CLASS_BODY.id());
            if (body != null && body.start() == start)
                return node;
        }

        for (SyntaxNode child : node.children()) {
            if (!(child instanceof SyntaxToken)) {
                SyntaxNode target = classWithBodyAt(child, start);
                if (target != null)
                    return target;
            }
        }

        return null;
    }

    private CodeAction resolveImplementation(CodeAction action, String offset) {
        int start;
        try {
            start = Integer.parseInt(offset);
        } catch (NumberFormatException exception) {
            return action.asUnavailable("Unsupported action");
        }

        SyntaxNode target = implementationTarget(root(), start);
        if (target == null)
            return action.asUnavailable("The type declaration is no longer available");

        var implementation = JavaMethodOverrides.missingImplementation(tree(), target, symbols(), context::checkActive);
        if (implementation == null)
            return action.asUnavailable("No missing methods to implement");

        SyntaxNode body = Objects.requireNonNull(JavaMethodOverrides.implementationBody(target));
        JavaMethodOverrides.Stubs stubs = implementation.generate();
        String newline = snapshot.text().contains("\r\n") ? "\r\n" : "\n";
        List<TextReplacement> replacements = new ArrayList<>();
        stubs.imports().forEach(insertion -> replacements.add(insertAt(insertion.offset(),
            insertion.text().replace("\n", newline))));
        insertMethods(target, body, stubs.declarations(), newline, replacements);
        return action.withEdit(WorkspaceEdit.builder(action.title())
            .replace(snapshot, replacements.toArray(TextReplacement[]::new))
            .build());
    }

    private @Nullable SyntaxNode implementationTarget(SyntaxNode node, int start) {
        context.checkActive();
        if (start < node.start() || start >= node.end())
            return null;

        SyntaxNode body = JavaMethodOverrides.implementationBody(node);
        if (body != null && body.start() == start)
            return node;

        for (SyntaxNode child : node.children()) {
            if (!(child instanceof SyntaxToken)) {
                SyntaxNode target = implementationTarget(child, start);
                if (target != null)
                    return target;
            }
        }

        return null;
    }

    private void insertMethods(
        SyntaxNode target,
        SyntaxNode body,
        List<String> methods,
        String newline,
        List<TextReplacement> replacements
    ) {
        String text = snapshot.text();
        int close = Objects.requireNonNull(JavaSemanticAnalyzer.directChild(body,
            JavaSyntaxKinds.tokenKind(JavaTokenType.CLOSE_BRACE).id())).start();
        int lineStart = text.lastIndexOf('\n', close - 1) + 1;
        boolean standalone = text.substring(lineStart, close).isBlank();
        int start = standalone ? lineStart : close;
        while (!standalone && start > lineStart && Character.isWhitespace(text.charAt(start - 1))) {
            start--;
        }

        String baseIndent = standalone ? text.substring(lineStart, close) : lineIndent(text, target.start());
        String indent = body.children().stream().filter(child -> !(child instanceof SyntaxToken))
            .map(child -> lineIndent(text, child.start()))
            .filter(candidate -> candidate.startsWith(baseIndent) && candidate.length() > baseIndent.length())
            .findFirst().orElse(baseIndent + (baseIndent.contains("\t") ? "\t" : "    "));
        String step = indent.substring(baseIndent.length());
        int openEnd = Objects.requireNonNull(JavaSemanticAnalyzer.directChild(body,
            JavaSyntaxKinds.tokenKind(JavaTokenType.OPEN_BRACE).id())).end();
        boolean hasContent = !text.substring(openEnd, start).isBlank();
        String prefix = standalone ? "" : newline;
        if (hasContent && (!standalone || !text.substring(text.lastIndexOf('\n', start - 2) + 1, start).isBlank())) {
            prefix += newline;
        }

        if (JavaSyntaxKinds.ENUM_BODY.id().equals(body.kind().id()) && JavaSemanticAnalyzer.directChild(body,
            JavaSyntaxKinds.tokenKind(JavaTokenType.SEMICOLON).id()) == null) {
            int delimiter = lastSignificantEnd(body, close);
            if (delimiter == start) {
                prefix = ";" + prefix;
            } else {
                replacements.add(insertAt(delimiter, ";"));
            }

            if (!hasContent) {
                prefix += newline;
            }
        }

        String rendered = methods.stream().map(method -> method.lines()
            .map(line -> line.isBlank() ? "" : indent + line.replace("\t", step))
            .collect(Collectors.joining(newline)))
            .collect(Collectors.joining(newline + newline));
        replacements.add(new TextReplacement(new TextRange(start, standalone ? start : close),
            prefix + rendered + newline + (standalone ? "" : baseIndent)));
    }

    private int lastSignificantEnd(SyntaxNode node, int before) {
        context.checkActive();
        if (node.start() >= before)
            return -1;

        if (node instanceof SyntaxToken token)
            return JavaSemanticAnalyzer.isTriviaToken(token) ? -1 : token.end();

        for (SyntaxNode child : node.children().reversed()) {
            int end = lastSignificantEnd(child, before);
            if (end >= 0)
                return end;
        }

        return -1;
    }

    private static String lineIndent(String text, int offset) {
        int start = text.lastIndexOf('\n', offset - 1) + 1;
        int end = start;
        while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }

        return text.substring(start, end);
    }

    private void discoverImportRemovals(
        CodeActionRequest request,
        List<TextEditorDiagnostic> diagnostics,
        List<CodeAction> actions
    ) {
        List<JavaImports.ImportDeclaration> imports = JavaImports.imports(root());
        if (imports.stream().noneMatch(declaration -> touches(request, diagnostics, declaration)))
            return;

        Set<Integer> duplicates = new HashSet<>();
        JavaImports.duplicateImports(root()).forEach(declaration -> duplicates.add(declaration.start()));
        Set<Integer> unused = new HashSet<>();
        JavaImports.unusedImports(root(), context::checkActive)
            .forEach(declaration -> unused.add(declaration.start()));
        for (JavaImports.ImportDeclaration declaration : imports) {
            context.checkActive();
            if (!touches(request, diagnostics, declaration))
                continue;

            String shown = (declaration.isStatic() ? "static " : "") + declaration.target();
            if (duplicates.contains(declaration.start())) {
                actions.add(CodeAction.deferred("Remove duplicate import '" + shown + "'",
                    REMOVE_DUPLICATE + declaration.start())
                    .withDiagnostics(fixed(diagnostics, DUPLICATE_IMPORT, declaration))
                    .asPreferred());
            } else if (unused.contains(declaration.start())) {
                actions.add(CodeAction.deferred("Remove unused import '" + shown + "'",
                    REMOVE_UNUSED + declaration.start())
                    .withDiagnostics(fixed(diagnostics, UNUSED_IMPORT, declaration))
                    .asPreferred());
            }
        }
    }

    private void discoverMissingImports(
        CodeActionRequest request,
        List<TextEditorDiagnostic> diagnostics,
        List<CodeAction> actions
    ) {
        Map<String, List<Reference>> touched = new LinkedHashMap<>();
        for (Reference reference : names().references()) {
            if (request.touches(reference.start(), reference.end()) || diagnostics.stream()
                .filter(diagnostic -> UNRESOLVED_CODES.contains(diagnostic.code()))
                .anyMatch(diagnostic -> diagnostic.location().range().start <= reference.start()
                    && reference.end() <= diagnostic.location().range().end)) {
                touched.computeIfAbsent(reference.name(), _ -> new ArrayList<>()).add(reference);
            }
        }

        for (Map.Entry<String, List<Reference>> entry : touched.entrySet()) {
            context.checkActive();
            String name = entry.getKey();
            List<Reference> references = entry.getValue();
            boolean annotation = references.stream().allMatch(Reference::annotation);
            Candidates candidates = candidates(name, annotation, references);
            if (candidates == null)
                continue;

            List<TextEditorDiagnostic> fixed = diagnostics.stream()
                .filter(diagnostic -> UNRESOLVED_CODES.contains(diagnostic.code()))
                .filter(diagnostic -> names().references().stream().anyMatch(other -> other.name()
                    .equals(name) && diagnostic.location().range().start <= other.start()
                    && other.end() <= diagnostic.location().range().end))
                .toList();
            if (!candidates.accessible()) {
                String shown = candidates.names().size() == 1 ? candidates.names().getFirst() : name;
                actions.add(CodeAction.unavailable("Import '" + shown + "'",
                    candidates.names().size() == 1
                        ? "'" + shown + "' is not accessible from this file"
                        : "No '" + name + "' is accessible from this file: " + listed(candidates.names()))
                    .withDiagnostics(fixed));
            } else if (candidates.names().size() > 1) {
                actions.add(CodeAction.unavailable("Import '" + name + "'",
                    "'" + name + "' is ambiguous: " + listed(candidates.names()))
                    .withDiagnostics(fixed));
            } else {
                actions.add(CodeAction.deferred("Import '" + candidates.names().getFirst() + "'",
                    ADD_IMPORT + (annotation ? "@" : "") + candidates.names().getFirst())
                    .withDiagnostics(fixed)
                    .asPreferred());
            }
        }
    }

    private CodeAction resolveRemoval(
        CodeAction action,
        String offset,
        List<JavaImports.ImportDeclaration> removable,
        String reason
    ) {
        int start;
        try {
            start = Integer.parseInt(offset);
        } catch (NumberFormatException exception) {
            return action.asUnavailable("Unsupported action");
        }

        for (JavaImports.ImportDeclaration declaration : removable) {
            if (declaration.start() != start)
                continue;

            TextRange range = removalRange(declaration);
            return action.withEdit(WorkspaceEdit.builder(action.title())
                .replace(snapshot, new TextReplacement(range, ""))
                .build());
        }

        return action.asUnavailable(reason);
    }

    private CodeAction resolveAddition(CodeAction action, String encoded) {
        boolean annotation = encoded.startsWith("@");
        String qualifiedName = annotation ? encoded.substring(1) : encoded;
        String name = qualifiedName.substring(qualifiedName.lastIndexOf('.') + 1);
        List<Reference> references = names().references().stream()
            .filter(reference -> reference.name().equals(name) && (!annotation || reference.annotation())).toList();
        Candidates candidates = references.isEmpty() ? null : candidates(name, annotation, references);
        if (candidates == null || !candidates.names().equals(List.of(qualifiedName)) || !candidates.accessible())
            return action.asUnavailable("'" + name + "' no longer needs this import");

        return action.withEdit(WorkspaceEdit.builder(action.title())
            .replace(snapshot, JavaImports.insertType(snapshot.text(), root(), JavaImports.imports(root()),
                qualifiedName))
            .build());
    }

    /**
     * Finds the types an import could make {@code name} refer to, or {@code null} when the name may already refer
     * to something in this file, so that adding an import is not provably a fix.
     */
    private @Nullable Candidates candidates(String name, boolean annotation, List<Reference> references) {
        if (names().declared().contains(name))
            return null;

        List<JavaImports.ImportDeclaration> imports = JavaImports.imports(root());
        if (imports.stream().anyMatch(declaration -> !declaration.isWildcard()
            && declaration.importedName().equals(name)))
            return null;

        JavaSymbolIndex index = symbols();
        List<JavaProjectSemanticIndex.SymbolDescriptor> named = index.lookupSimpleName(name);
        context.checkActive();
        boolean nestedOrField = named.stream().anyMatch(symbol -> symbol.kind() == JavaSymbolKind.FIELD
            || symbol.kind() instanceof JavaSymbolKind kind && TYPE_KINDS.contains(kind) && !symbol.isTopLevel());
        if (isType(index, "java.lang." + name) || isType(index, qualify(names().packageName(), name)))
            return null;

        for (JavaImports.ImportDeclaration declaration : imports) {
            if (!declaration.isWildcard())
                continue;

            String owner = declaration.owner();
            if (declaration.isStatic()) {
                if (nestedOrField)
                    return null;

                continue;
            }

            if (isType(index, owner + "." + name))
                return null;

            boolean ownerIsType = isType(index, owner);
            if (!ownerIsType && !index.containsPackage(owner))
                return null;

            if (ownerIsType && nestedOrField)
                return null;
        }

        Map<String, JavaProjectSemanticIndex.SymbolDescriptor> types = new TreeMap<>();
        for (JavaProjectSemanticIndex.SymbolDescriptor symbol : named) {
            if (!(symbol.kind() instanceof JavaSymbolKind kind) || !TYPE_KINDS.contains(kind) || !symbol.isTopLevel()
                || annotation && kind != JavaSymbolKind.ANNOTATION)
                continue;

            String qualifiedName = symbol.qualifiedName();
            if (qualifiedName == null || qualifiedName.indexOf('.') < 0 || qualifiedName.indexOf('$') >= 0
                || !qualifiedName.substring(qualifiedName.lastIndexOf('.') + 1).equals(name)
                || JavaImports.hiddenJdkPackage(qualifiedName.substring(0, qualifiedName.lastIndexOf('.'))))
                continue;

            types.merge(qualifiedName, symbol, (first, second) -> accessible(first) ? first : second);
        }

        if (types.isEmpty() || names().inherits() && references.stream().allMatch(this::resolves))
            return null;

        List<String> accessible = types.entrySet().stream()
            .filter(type -> accessible(type.getValue()))
            .map(Map.Entry::getKey)
            .toList();
        // A type that cannot be imported never competes with one that can.
        return accessible.isEmpty()
            ? new Candidates(List.copyOf(types.keySet()), false)
            : new Candidates(accessible, true);
    }

    private static boolean accessible(JavaProjectSemanticIndex.SymbolDescriptor symbol) {
        return symbol.descriptor() != null && "public".equals(symbol.descriptor().metadata().visibility());
    }

    private boolean resolves(Reference reference) {
        JavaRuleContext rules = resolution();
        return rules.resolvedSymbol(reference.node()).isPresent()
            || !reference.name().equals(rules.resolveQualifiedTypeName(reference.name(), reference.node()));
    }

    private JavaRuleContext resolution() {
        if (resolution == null) {
            var model = JavaSemanticAnalyzer.analyzeFacts(tree(), symbols(), context::checkActive);
            resolution = new JavaRuleContext(snapshot.uri(), snapshot.text(), model, symbols(), context::checkActive);
        }

        return resolution;
    }

    private static boolean isType(JavaSymbolIndex index, String qualifiedName) {
        return index.lookupQualifiedName(qualifiedName).stream()
            .anyMatch(symbol -> symbol.kind() instanceof JavaSymbolKind kind && TYPE_KINDS.contains(kind));
    }

    private static TextReplacement insertAt(int offset, String text) {
        return new TextReplacement(new TextRange(offset, offset), text);
    }

    private TextRange removalRange(JavaImports.ImportDeclaration declaration) {
        String text = snapshot.text();
        int lineStart = text.lastIndexOf('\n', declaration.start() - 1) + 1;
        int newline = text.indexOf('\n', declaration.end());
        int lineEnd = newline < 0 ? text.length() : newline;
        if (text.substring(lineStart, declaration.start()).isBlank()
            && text.substring(declaration.end(), lineEnd).isBlank())
            return new TextRange(lineStart, newline < 0 ? text.length() : newline + 1);

        int end = declaration.end();
        while (end < lineEnd && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }

        return new TextRange(declaration.start(), end);
    }

    private List<TextEditorDiagnostic> currentDiagnostics(List<TextEditorDiagnostic> diagnostics) {
        List<TextEditorDiagnostic> current = new ArrayList<>();
        for (TextEditorDiagnostic diagnostic : diagnostics) {
            try {
                diagnostic.location().validateAgainst(snapshot);
                current.add(diagnostic);
            } catch (IllegalArgumentException | IndexOutOfBoundsException exception) {
                // Diagnostics of another revision say nothing about this one.
            }
        }

        return List.copyOf(current);
    }

    private static boolean touches(
        CodeActionRequest request,
        List<TextEditorDiagnostic> diagnostics,
        JavaImports.ImportDeclaration declaration
    ) {
        return request.touches(declaration.start(), declaration.end()) || diagnostics.stream()
            .filter(diagnostic -> UNUSED_IMPORT.equals(diagnostic.code())
                || DUPLICATE_IMPORT.equals(diagnostic.code()))
            .anyMatch(diagnostic -> within(diagnostic, declaration));
    }

    private static List<TextEditorDiagnostic> fixed(
        List<TextEditorDiagnostic> diagnostics,
        String code,
        JavaImports.ImportDeclaration declaration
    ) {
        return diagnostics.stream()
            .filter(diagnostic -> code.equals(diagnostic.code()) && within(diagnostic, declaration))
            .toList();
    }

    private static boolean within(TextEditorDiagnostic diagnostic, JavaImports.ImportDeclaration declaration) {
        return within(diagnostic, declaration.start(), declaration.end());
    }

    private static boolean within(TextEditorDiagnostic diagnostic, int start, int end) {
        TextRange range = diagnostic.location().range();
        return range.start >= start && range.end <= end;
    }

    private static String listed(List<String> candidates) {
        String shown = String.join(", ", candidates.subList(0, Math.min(LISTED_CANDIDATES, candidates.size())));
        return candidates.size() > LISTED_CANDIDATES
            ? shown + " and " + (candidates.size() - LISTED_CANDIDATES) + " more"
            : shown;
    }

    private static String qualify(String packageName, String name) {
        return packageName.isEmpty() ? name : packageName + "." + name;
    }

    private SyntaxNode root() {
        return tree().root();
    }

    private SyntaxTree tree() {
        if (tree == null) {
            tree = JavaSyntaxParser.parse(Objects.requireNonNull(snapshot), context::checkActive);
        }

        return tree;
    }

    private JavaSymbolIndex symbols() {
        if (symbols == null) {
            symbols = capture.apply(context);
        }

        return symbols;
    }

    private Names names() {
        if (names == null) {
            names = Names.collect(root(), context::checkActive);
        }

        return names;
    }

    private record Candidates(List<String> names, boolean accessible) {
    }

    /**
     * A simple name used where an import could make it refer to a type: the first identifier of a type reference,
     * the qualifier of a member access or method reference, or the name of an annotation.
     */
    private record Reference(String name, int start, int end, boolean annotation, SyntaxNode node) {
    }

    /**
     * Names of one compilation unit: importable references, names declared anywhere in it and whether any of its
     * types inherits members.
     */
    private record Names(
        List<Reference> references,
        Set<String> declared,
        boolean inherits,
        String packageName
    ) {
        private static Names collect(SyntaxNode root, Runnable check) {
            List<Reference> references = new ArrayList<>();
            Set<String> declared = new HashSet<>();
            boolean inherits = false;
            String packageName = "";
            List<SyntaxToken> tokens = new ArrayList<>();
            for (SyntaxNode child : root.children()) {
                if (child.kind().id().equals("JAVA_PACKAGE_DECLARATION")) {
                    packageName = packageName(child);
                }
            }

            Deque<SyntaxNode> pending = new ArrayDeque<>(root.children());
            int visited = 0;
            while (!pending.isEmpty()) {
                if ((++visited & 255) == 0) {
                    check.run();
                }

                SyntaxNode node = pending.removeFirst();
                String kind = node.kind().id();
                if (SKIPPED_DECLARATIONS.contains(kind))
                    continue;

                inherits |= INHERITING.contains(kind);
                if (node instanceof SyntaxToken token) {
                    tokens.add(token);
                    continue;
                }

                node.children().reversed().forEach(pending::addFirst);
            }

            for (int index = 0; index < tokens.size(); index++) {
                SyntaxToken token = tokens.get(index);
                if (!token.kind().id().equals(IDENTIFIER))
                    continue;

                String name = JavaUnicodeEscapes.translate(token.text());
                SyntaxNode parent = token.parent().orElse(null);
                String parentKind = parent == null ? "" : parent.kind().id();
                switch (parentKind) {
                    case TYPE_REFERENCE -> {
                        if (firstIdentifier(parent) == token) {
                            references.add(new Reference(name, token.start(), token.end(), false, parent));
                        }
                    }

                    case NAME_EXPRESSION -> {
                        if (qualifier(tokens, index)) {
                            references.add(new Reference(name, token.start(), token.end(), false, parent));
                        }
                    }

                    case QUALIFIED_NAME -> {
                        if (parent.parent().filter(grand -> grand.kind().id().equals(ANNOTATION)).isEmpty()) {
                            declared.add(name);
                        } else if (firstIdentifier(parent) == token && significant(tokens, index, 1)
                            .filter(next -> next.kind().id().equals("JAVA_TOKEN_DOT")).isEmpty()) {
                            references.add(new Reference(name, token.start(), token.end(), true, parent));
                        }
                    }

                    case ANNOTATION -> {
                    }

                    default -> declared.add(name);
                }
            }

            check.run();
            return new Names(List.copyOf(references), Set.copyOf(declared), inherits, packageName);
        }

        private static @Nullable SyntaxNode firstIdentifier(SyntaxNode node) {
            for (SyntaxNode child : node.children()) {
                if (child.kind().id().equals(IDENTIFIER))
                    return child;

                if (!child.kind().id().equals("JAVA_TOKEN_WHITESPACE") && !child.kind().id().endsWith("_COMMENT"))
                    return null;
            }

            return null;
        }

        private static boolean qualifier(List<SyntaxToken> tokens, int index) {
            boolean qualifies = significant(tokens, index, 1)
                .map(next -> next.text().equals(".") || next.text().equals("::")).orElse(false);
            boolean selected = significant(tokens, index, -1)
                .map(previous -> previous.text().equals(".") || previous.text().equals("::")).orElse(false);
            return qualifies && !selected;
        }

        private static Optional<SyntaxToken> significant(List<SyntaxToken> tokens, int index, int step) {
            for (int next = index + step; next >= 0 && next < tokens.size(); next += step) {
                String kind = tokens.get(next).kind().id();
                if (!kind.equals("JAVA_TOKEN_WHITESPACE") && !kind.endsWith("_COMMENT"))
                    return Optional.of(tokens.get(next));
            }

            return Optional.empty();
        }

        private static String packageName(SyntaxNode declaration) {
            var name = new StringBuilder();
            Deque<SyntaxNode> pending = new ArrayDeque<>(declaration.children());
            while (!pending.isEmpty()) {
                SyntaxNode node = pending.removeFirst();
                if (node instanceof SyntaxToken token) {
                    if (token.kind().id().equals(IDENTIFIER) || token.kind().id().equals("JAVA_TOKEN_DOT")) {
                        name.append(JavaUnicodeEscapes.translate(token.text()));
                    }
                } else if (!node.kind().id().equals(ANNOTATION)) {
                    node.children().reversed().forEach(pending::addFirst);
                }
            }

            return name.toString();
        }
    }
}
