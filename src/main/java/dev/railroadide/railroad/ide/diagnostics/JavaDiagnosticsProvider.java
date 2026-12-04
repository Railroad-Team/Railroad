package dev.railroadide.railroad.ide.diagnostics;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.ide.ProjectWorkspaceConfiguration;
import dev.railroadide.railroad.ide.diagnostics.EditorDiagnostic.TextEditorDiagnostic;
import dev.railroadide.railroad.ide.diagnostics.rules.java.JavaSemanticRules;
import dev.railroadide.railroad.ide.language.LanguageSupportRegistry;
import dev.railroadide.railroad.ide.language.impl.JavaLanguageSupport;
import dev.railroadide.railroad.ide.language.impl.index.JavaWorkspaceAnalysis;
import dev.railroadide.railroad.ide.language.index.ProjectIndexContext;
import java.util.function.Function;
import dev.railroadide.railroad.ide.sst.document.api.DocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.DocumentUri;
import dev.railroadide.railroad.ide.sst.document.api.TextDocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.Location.TextLocation;
import dev.railroadide.railroad.ide.sst.impl.java.JavaSemanticAnalyzer;
import dev.railroadide.railroad.ide.sst.impl.java.JavaMethodOverrides;
import dev.railroadide.railroad.ide.sst.impl.java.JavaSyntaxParser;
import dev.railroadide.railroad.ide.sst.project.JavaSymbolIndex;
import dev.railroadide.railroad.ide.sst.semantic.api.SemanticDiagnostic;
import dev.railroadide.railroad.ide.sst.semantic.api.SemanticModel;
import dev.railroadide.railroad.ide.sst.provider.api.ProviderExecutor;
import dev.railroadide.railroad.ide.sst.request.api.*;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.plugin.spi.inspection.JavaInspectionRuleProvider;
import dev.railroadide.railroad.plugin.spi.inspection.JavaRuleContext;

import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.Nullable;

import dev.railroadide.railroad.ide.diagnostics.DiagnosticSeverity;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Map;
import java.util.Set;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceConfigurationSnapshot;

/**
 * Diagnostics provider backed by the SST semantic analyzer.
 */
public final class JavaDiagnosticsProvider implements DiagnosticsProvider<TextEditorDiagnostic> {
    private final Project project;
    private final JavaSymbolIndex projectIndex;
    private final Function<RequestContext, JavaWorkspaceAnalysis> analysis;
    private final ProjectIndexContext indexContext;

    /**
     * Creates diagnostics using a supplied index or the shared Java analysis context.
     *
     * @param project project being analyzed, or null for standalone diagnostics
     * @param projectIndex shared symbol index, or null to obtain analysis for each request
     */
    public JavaDiagnosticsProvider(Project project, JavaSymbolIndex projectIndex) {
        this(project, projectIndex, JavaLanguageSupport.analysisContextProvider()::index);
    }

    /**
     * Creates diagnostics with a caller-supplied request analysis function.
     *
     * @param project project being analyzed, or null for standalone diagnostics
     * @param projectIndex shared symbol index, or null to obtain analysis for each request
     * @param analysis captures Java analysis for the request workspace and cancellation controls
     */
    public JavaDiagnosticsProvider(
        Project project,
        @Nullable JavaSymbolIndex projectIndex,
        Function<RequestContext, JavaWorkspaceAnalysis> analysis
    ) {
        this(project, projectIndex, analysis, null);
    }

    private JavaDiagnosticsProvider(
        Project project,
        JavaSymbolIndex projectIndex,
        Function<RequestContext, JavaWorkspaceAnalysis> analysis,
        ProjectIndexContext indexContext
    ) {
        this.project = project;
        this.projectIndex = projectIndex;
        this.analysis = Objects.requireNonNull(analysis, "analysis");
        this.indexContext = indexContext;
    }

    private static final Duration INSPECTION_BUDGET = Duration.ofSeconds(5);
    private static final Set<String> RESOLUTION_CODES = Set.of("SEM_AMBIGUOUS_CALL", "SEM_UNRESOLVED_CALL",
        "SEM_UNRESOLVED_IMPORT",
        "SEM_UNRESOLVED_MEMBER", "SEM_UNRESOLVED_NAME", "SEM_UNRESOLVED_TYPE",
        JavaSemanticRules.MISSING_METHOD_IMPLEMENTATIONS.id(), JavaSemanticRules.NO_DEFAULT_SUPER_CONSTRUCTOR.id());

    @Override
    public @NotNull FeatureResult<List<TextEditorDiagnostic>> compute(FeatureRequestContext context) {
        context.checkActive();
        JavaSymbolIndex index = projectIndex;
        if (index == null) {
            index = indexContext == null ? analysis.apply(context) : liveIndex(context.documentSnapshot());
        }

        List<TextEditorDiagnostic> diagnostics = compute(context.documentSnapshot(), index, context);
        if (ProjectWorkspaceConfiguration.dependenciesPending(context.workspaceSnapshot().configuration())) {
            diagnostics = diagnostics.stream().filter(diagnostic -> !RESOLUTION_CODES.contains(diagnostic.code()))
                .toList();
        }

        context.checkActive();
        return new FeatureResult<>(context, diagnostics);
    }

    @Override
    public @NotNull List<TextEditorDiagnostic> compute(
        WorkspaceSnapshot workspace,
        DocumentId id
    ) {
        var context = new FeatureRequestContext(workspace, workspace.document(id).orElseThrow(),
            () -> Thread.currentThread().isInterrupted(), Deadline.none());
        return compute(context).value();
    }

    /**
     * Creates diagnostics without project indexing; the snapshot supplies the document URI.
     */
    public JavaDiagnosticsProvider() {
        this(null, null);
    }

    /**
     * Creates diagnostics that resolve a symbol index from the supplied project.
     *
     * @param project the project being analyzed
     */
    public JavaDiagnosticsProvider(Project project) {
        this(project, null);
    }

    /**
     * Creates diagnostics using the source index and module configuration shared by a project scan.
     *
     * @param context the project and semantic context to inspect
     */
    public JavaDiagnosticsProvider(ProjectDiagnosticsContext context) {
        this(context.project(), null, JavaLanguageSupport.analysisContextProvider()::index, context.indexContext());
    }

    @Override
    public @NotNull List<TextEditorDiagnostic> compute(DocumentSnapshot snapshot) {
        var workspace = new WorkspaceSnapshot("standalone-java-diagnostics", Map.of(snapshot.id(), snapshot),
            new WorkspaceConfigurationSnapshot(0, Set.of()), 0);
        var context = new FeatureRequestContext(workspace, snapshot, () -> Thread.currentThread().isInterrupted(),
            Deadline.none());
        return compute(snapshot, liveIndex(snapshot), context);
    }

    private JavaSymbolIndex liveIndex(DocumentSnapshot snapshot) {
        if (projectIndex != null || project == null)
            return projectIndex;

        var indexes = JavaLanguageSupport.analysisContextProvider();
        return indexContext == null
            ? indexes.indexForDocument(project, snapshot)
            : indexes.indexForDocument(indexContext, snapshot);
    }

    private List<TextEditorDiagnostic> compute(
        DocumentSnapshot snapshot,
        JavaSymbolIndex symbolIndex,
        FeatureRequestContext context
    ) {
        context.checkActive();
        var language = LanguageSupportRegistry.getExpected(JavaLanguageSupport.LANGUAGE_ID);
        Optional<String> snapshotText = TextDocumentSnapshot.unwrap(snapshot, language.languageId());

        if (snapshotText.isEmpty())
            return List.of();

        String document = snapshotText.get();

        var parsed = JavaSyntaxParser.parseWithDiagnostics(context);
        SemanticModel semanticModel = JavaSemanticAnalyzer.analyzeFacts(parsed.tree(), symbolIndex,
            context::checkActive);
        TextDocumentSnapshot textSnapshot = (TextDocumentSnapshot) snapshot;
        List<TextEditorDiagnostic> diagnostics = new ArrayList<>();
        parsed.diagnostics().forEach(diagnostic -> {
            context.checkActive();
            diagnostics.add(new TextEditorDiagnostic(
                TextLocation.from(textSnapshot, diagnostic.startOffset(), diagnostic.endOffset()),
                switch (diagnostic.severity()) {
                    case ERROR -> DiagnosticSeverity.ERROR;
                    case WARNING -> DiagnosticSeverity.WARNING;
                    case INFO -> DiagnosticSeverity.INFORMATION;
                },
                diagnostic.code(), diagnostic.message(), "railroad:java-parser", DiagnosticOrigin.SYNTAX,
                Set.of(), List.of(), null));
        });

        semanticModel.diagnostics().forEach(diagnostic -> diagnostics.add(toEditorDiagnostic(textSnapshot,
            diagnostic, "railroad:java-semantic", DiagnosticOrigin.SEMANTIC)));
        JavaMethodOverrides.diagnostics(semanticModel, symbolIndex, context::checkActive).forEach(
            diagnostic -> diagnostics.add(toEditorDiagnostic(textSnapshot, diagnostic, "railroad:java-semantic",
                DiagnosticOrigin.SEMANTIC)));
        diagnostics.addAll(runRegisteredInspections(textSnapshot, document, semanticModel, symbolIndex, context));
        context.checkActive();
        return List.copyOf(diagnostics);
    }

    private static TextEditorDiagnostic toEditorDiagnostic(
        TextDocumentSnapshot snapshot,
        SemanticDiagnostic diagnostic,
        String source,
        DiagnosticOrigin origin
    ) {
        DiagnosticSeverity kind = switch (diagnostic.severity()) {
            case ERROR -> DiagnosticSeverity.ERROR;
            case WARNING -> DiagnosticSeverity.WARNING;
            case INFO -> DiagnosticSeverity.INFORMATION;
        };

        int start = Math.clamp(diagnostic.startOffset(), 0, snapshot.text().length());
        int end = Math.clamp(diagnostic.endOffset(), start, snapshot.text().length());
        return new TextEditorDiagnostic(TextLocation.from(snapshot, start, end), kind,
            diagnostic.code(), diagnostic.message(), source, origin, Set.of(), List.of(), null);
    }

    private List<TextEditorDiagnostic> runRegisteredInspections(
        TextDocumentSnapshot snapshot,
        String document,
        SemanticModel semanticModel,
        JavaSymbolIndex symbolIndex,
        FeatureRequestContext request
    ) {
        List<TextEditorDiagnostic> diagnostics = new ArrayList<>();
        DocumentUri documentUri = snapshot.uri();

        for (JavaInspectionRuleProvider provider : sortedRuleProviders()) {
            request.checkActive();
            if (provider == null)
                continue;

            try {
                List<SemanticDiagnostic> produced = ProviderExecutor.shared().executeWithContext(
                    "inspection:java:" + provider.id(), request, INSPECTION_BUDGET, child -> {
                        var context = new JavaRuleContext(documentUri, document, semanticModel, symbolIndex,
                            child::checkActive);
                        return JavaInspectionRuleEngine.collectDiagnostics(provider, context);
                    });

                request.checkActive();
                produced.forEach(diagnostic -> diagnostics.add(toEditorDiagnostic(snapshot, diagnostic,
                    provider.id(), DiagnosticOrigin.INSPECTION)));
            } catch (CancellationException exception) {
                request.checkActive();
                // A provider's own cancellation or deadline does not cancel healthy sibling providers.
            } catch (Exception exception) {
                Railroad.LOGGER.error("Plugin Java inspection rule provider '{}' failed for {}", provider.id(),
                    documentUri, exception);
            }
        }

        request.checkActive();
        return List.copyOf(diagnostics);
    }

    private static List<JavaInspectionRuleProvider> sortedRuleProviders() {
        return JavaInspectionRegistries.ruleProviderEntries().entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .map(Map.Entry::getValue)
            .toList();
    }
}
