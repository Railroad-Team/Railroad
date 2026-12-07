package dev.railroadide.railroad.ide.diagnostics;

import com.google.gson.JsonObject;
import dev.railroadide.railroad.Services;
import dev.railroadide.railroad.ide.WorkspaceModes;
import dev.railroadide.railroad.gradle.project.GradleManager;
import dev.railroadide.railroad.ide.debug.DebuggingManager;
import dev.railroadide.railroad.ide.runconfig.session.RunSessionManager;
import dev.railroadide.railroad.ide.diagnostics.EditorDiagnostic.TextEditorDiagnostic;
import dev.railroadide.railroad.ide.diagnostics.inspections.CoreNameResolutionInspection;
import dev.railroadide.railroad.ide.language.LanguageSupportRegistry;
import dev.railroadide.railroad.ide.language.impl.JavaLanguageSupport;
import dev.railroadide.railroad.ide.runconfig.RunConfigurationManager;
import dev.railroadide.railroad.ide.sst.document.api.BackingKind;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.document.api.DocumentOrigin;
import dev.railroadide.railroad.ide.sst.document.api.DocumentUri;
import dev.railroadide.railroad.ide.sst.document.api.DocumentVersion;
import dev.railroadide.railroad.ide.sst.document.api.ProvenanceKind;
import dev.railroadide.railroad.ide.sst.document.api.TextDocumentSnapshot;
import dev.railroadide.railroad.ide.sst.semantic.api.SemanticDiagnostic;
import dev.railroadide.railroad.java.JDK;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.plugin.spi.inspection.JavaInspectionRule;
import dev.railroadide.railroad.plugin.spi.inspection.JavaInspectionRuleProvider;
import dev.railroadide.railroad.plugin.spi.inspection.JavaInspectionRuleReporter;
import dev.railroadide.railroad.plugin.spi.inspection.JavaRuleContext;
import dev.railroadide.railroad.project.License;
import dev.railroadide.railroad.project.data.ProjectDataStore;
import dev.railroadide.railroad.project.facet.Facet;
import dev.railroadide.railroad.project.facet.FacetType;
import dev.railroadide.railroad.vcs.git.GitManager;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

import dev.railroadide.railroad.ide.diagnostics.DiagnosticSeverity;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import dev.railroadide.railroad.ide.sst.document.api.WorkspaceConfigurationSnapshot;
import java.util.Set;
import dev.railroadide.railroad.ide.language.LanguageSupports;
import dev.railroadide.railroad.ide.language.index.ProjectLanguageIndexService;
import dev.railroadide.railroad.ide.sst.document.api.TextRange;

import static org.junit.jupiter.api.Assertions.*;

public class JavaDiagnosticsProviderTest {
    private static final String PLUGIN_RULE_PROVIDER_ID = "test:plugin-rule-provider";
    private static final String PLUGIN_RULE_ID = "PLUGIN_RULE_WARNING";

    @Test
    public void publishesTheExpectedTokenAtTheParserRecoveryLocation() {
        String source = "class Example { void run() { use(1; } }";
        var snapshot = new TextDocumentSnapshot(DocumentId.create(),
            DocumentUri.virtual("test", "/Example.java"), DocumentVersion.initial(),
            JavaLanguageSupport.LANGUAGE_ID, source, StandardCharsets.UTF_8);
        TextEditorDiagnostic diagnostic = new JavaDiagnosticsProvider().compute(snapshot).stream()
            .filter(item -> "JAVA_MISSING_TOKEN".equals(item.code()))
            .findFirst().orElseThrow();
        assertEquals("Expected ')' to close the argument list", diagnostic.message(null));
        assertEquals(DiagnosticSeverity.ERROR, diagnostic.kind());
        assertEquals(source.indexOf(';'), diagnostic.location().range().start);
        assertEquals(source.indexOf(';'), diagnostic.location().range().end);
    }

    @Test
    public void reportsConstructorMismatchesEvenWhenTheEditorRecoversAConstructorBinding() {
        String source = """
            class Example {
                static class Count { Count(int count) {} }
                static class Action { Action(Runnable action) {} }
                static class Default {}
                record Entry(int row, String... labels) {
                    Entry {}
                    Entry(boolean enabled) { this(0); }
                }

                void use() {
                    new Count(new Object());
                    new Action(() -> {}, 1);
                    new Default(new Object());
                    new Entry("wrong");
                    new Count(Integer.valueOf(2));
                    new Action(() -> {});
                    new Default();
                    new Entry(1, "one", "two");
                    new Entry(true);
                    new Count(missing);
                    new Entry(1, );
                }
            }
            """;
        var snapshot = new TextDocumentSnapshot(DocumentId.create(),
            DocumentUri.virtual("test", "/Example.java"), DocumentVersion.initial(),
            JavaLanguageSupport.LANGUAGE_ID, source, StandardCharsets.UTF_8);
        List<TextEditorDiagnostic> errors = new JavaDiagnosticsProvider().compute(snapshot).stream()
            .filter(diagnostic -> "SEM_UNRESOLVED_CALL".equals(diagnostic.code()))
            .toList();
        assertTrue(errors.stream().allMatch(diagnostic -> diagnostic.kind() == DiagnosticSeverity.ERROR));
        assertEquals(List.of("Count", "Action", "Default", "Entry"), errors.stream().map(diagnostic -> {
            TextRange range = diagnostic.location().range();
            return source.substring(range.start, range.end).strip();
        }).toList());
    }

    @Test
    public void coreSemanticInspectionIsRegisteredAndProducesDiagnostics() {
        JavaInspectionRuleProvider core = JavaInspectionRegistries.getRuleProvider(CoreNameResolutionInspection.ID);
        assertNotNull(core);

        var provider = new JavaDiagnosticsProvider();
        var snapshot = new TextDocumentSnapshot(
            DocumentId.create(),
            DocumentUri.fromPath(Path.of("Example.java")),
            DocumentVersion.initial(),
            JavaLanguageSupport.LANGUAGE_ID,
            """
                    class Example {
                        void run() {
                            missing = 1;
                        }
                    }
                """,
            StandardCharsets.UTF_8);

        List<TextEditorDiagnostic> diagnostics = provider.compute(snapshot);

        assertTrue(diagnostics.stream().anyMatch(diagnostic -> "SEM_UNRESOLVED_NAME".equals(diagnostic.code())));
    }

    @Test
    public void reportsPublicClassFilenameMismatchInGeneratedVirtualDocument() {
        ensureJavaLanguageSupportRegistered();
        var snapshot = new TextDocumentSnapshot(
            DocumentId.create(),
            DocumentUri.virtual("generated", "/demo/Expected.java"),
            DocumentVersion.initial(),
            JavaLanguageSupport.LANGUAGE_ID,
            new DocumentOrigin(BackingKind.VIRTUAL, ProvenanceKind.GENERATED),
            "public class Wrong {}",
            StandardCharsets.UTF_8);
        var provider = new JavaDiagnosticsProvider();

        assertTrue(snapshot.uri().filePath().isEmpty());

        List<TextEditorDiagnostic> diagnostics = assertDoesNotThrow(() -> provider.compute(snapshot));

        TextEditorDiagnostic mismatch = diagnostics.stream()
            .filter(diagnostic -> "SEM_PUBLIC_CLASS_NOT_NAMED_AFTER_FILE".equals(diagnostic.code()))
            .findFirst()
            .orElse(null);
        assertNotNull(mismatch, "Generated virtual documents must receive the public-class-filename inspection");
        assertEquals(DiagnosticSeverity.ERROR, mismatch.kind());
        assertEquals("Public class 'Wrong' must be declared in a file named 'Expected.java'", mismatch.message());
    }

    @Test
    public void runsRegisteredPluginRuleProviders() {
        String id = PLUGIN_RULE_PROVIDER_ID + "-" + UUID.randomUUID();
        JavaInspectionRuleProvider provider = new TestJavaInspectionRuleProvider(id);

        try {
            JavaInspectionRegistries.registerRuleProvider(id, provider);
            var providerRunner = new JavaDiagnosticsProvider();
            var snapshot = new TextDocumentSnapshot(
                DocumentId.create(),
                DocumentUri.fromPath(Path.of("Example.java")),
                DocumentVersion.initial(),
                JavaLanguageSupport.LANGUAGE_ID,
                "class Example {}",
                StandardCharsets.UTF_8);

            List<TextEditorDiagnostic> diagnostics = providerRunner.compute(snapshot);
            assertTrue(diagnostics.stream().anyMatch(diagnostic -> PLUGIN_RULE_ID.equals(diagnostic.code())));
            assertTrue(diagnostics.stream().anyMatch(diagnostic -> diagnostic.kind() == DiagnosticSeverity.WARNING));
            TextEditorDiagnostic pluginDiagnostic = diagnostics.stream()
                .filter(diagnostic -> PLUGIN_RULE_ID.equals(diagnostic.code())).findFirst().orElseThrow();
            assertEquals(id, pluginDiagnostic.source());
            assertEquals(DiagnosticOrigin.INSPECTION, pluginDiagnostic.origin());
            assertEquals(snapshot.version(), pluginDiagnostic.location().documentVersion());
        } finally {
            if (JavaInspectionRegistries.containsRuleProvider(id)) {
                JavaInspectionRegistries.unregisterRuleProvider(id);
            }
        }
    }

    @Test
    public void syntaxAndInspectionReportsShareTheVersionedEditorModel() {
        ensureJavaLanguageSupportRegistered();
        var snapshot = new TextDocumentSnapshot(DocumentId.create(),
            DocumentUri.virtual("diagnostics", "/Broken.java"), new DocumentVersion(7),
            JavaLanguageSupport.LANGUAGE_ID, "class Broken { void run( { missing = 1; }", StandardCharsets.UTF_8);
        List<TextEditorDiagnostic> diagnostics = new JavaDiagnosticsProvider().compute(snapshot);
        assertTrue(diagnostics.stream().anyMatch(diagnostic -> diagnostic.origin() == DiagnosticOrigin.SYNTAX));
        diagnostics.forEach(diagnostic -> {
            assertEquals(snapshot.version(), diagnostic.location().documentVersion());
            assertFalse(diagnostic.source().equals("unspecified"));
            assertDoesNotThrow(() -> diagnostic.location().validateAgainst(snapshot));
        });
    }

    @Test
    public void supportsRuleSettingsOverridesAndDisabling() {
        try {
            JavaInspectionRuleSettings.setRuleEnabled("SEM_UNRESOLVED_NAME", false);
            var provider = new JavaDiagnosticsProvider();
            var snapshot = new TextDocumentSnapshot(
                DocumentId.create(),
                DocumentUri.fromPath(Path.of("Example.java")),
                DocumentVersion.initial(),
                JavaLanguageSupport.LANGUAGE_ID,
                """
                        class Example {
                            void run() {
                                missing = 1;
                            }
                        }
                    """,
                StandardCharsets.UTF_8);

            List<TextEditorDiagnostic> disabledDiagnostics = provider.compute(snapshot);
            assertFalse(
                disabledDiagnostics.stream().anyMatch(diagnostic -> "SEM_UNRESOLVED_NAME".equals(diagnostic.code())));
        } finally {
            JavaInspectionRuleSettings.resetAll();
        }

        try {
            JavaInspectionRuleSettings.setSeverityOverride("SEM_UNRESOLVED_NAME",
                SemanticDiagnostic.Severity.INFO);
            var provider = new JavaDiagnosticsProvider();
            var snapshot = new TextDocumentSnapshot(
                DocumentId.create(),
                DocumentUri.fromPath(Path.of("Example.java")),
                DocumentVersion.initial(),
                JavaLanguageSupport.LANGUAGE_ID,
                """
                        class Example {
                            void run() {
                                missing = 1;
                            }
                        }
                    """,
                StandardCharsets.UTF_8);

            List<TextEditorDiagnostic> overriddenDiagnostics = provider.compute(snapshot);
            TextEditorDiagnostic unresolved = overriddenDiagnostics.stream()
                .filter(diagnostic -> "SEM_UNRESOLVED_NAME".equals(diagnostic.code()))
                .findFirst()
                .orElse(null);
            assertNotNull(unresolved);
            assertEquals(DiagnosticSeverity.INFORMATION, unresolved.kind());
        } finally {
            JavaInspectionRuleSettings.resetAll();
        }
    }

    @Test
    public void exportPathResolvesGitCommandBuilderCallsForSingleFile() throws Exception {
        ensureJavaLanguageSupportRegistered();
        Path projectRoot = Path.of(".").toAbsolutePath().normalize();
        Path file = projectRoot.resolve("src/main/java/dev/railroadide/railroad/vcs/git/GitCommands.java");
        Project project = new TestProject(projectRoot);
        ProjectLanguageIndexService.Session session = Services.PROJECT_LANGUAGE_INDEX_SERVICE.openProject(project);
        var indexes = JavaLanguageSupport.analysisContextProvider();
        var configuration = new WorkspaceConfigurationSnapshot(0, Set.of());
        indexes.adoptConfiguration(session, indexes.prepareConfiguration(session, configuration));
        try {
            ProjectDiagnosticsContext context = ProjectDiagnosticsContext.create(project);
            var provider = new JavaDiagnosticsProvider(context);
            var snapshot = new TextDocumentSnapshot(
                DocumentId.create(),
                DocumentUri.fromPath(file),
                DocumentVersion.initial(),
                JavaLanguageSupport.LANGUAGE_ID,
                Files.readString(file),
                StandardCharsets.UTF_8);

            List<String> unresolved = provider.compute(snapshot).stream()
                .filter(diagnostic -> "SEM_UNRESOLVED_CALL".equals(diagnostic.code()))
                .filter(diagnostic -> diagnostic.message(null).contains("'addArgs'")
                    || diagnostic.message(null).contains("'build'"))
                .map(diagnostic -> "line " + diagnostic.location().line()
                    + ", column " + diagnostic.location().column()
                    + ": " + diagnostic.message(null))
                .toList();

            assertTrue(unresolved.isEmpty(), () -> String.join(System.lineSeparator(), unresolved));
        } finally {
            Services.PROJECT_LANGUAGE_INDEX_SERVICE.closeProject(session);
            indexes.closeSession(session);
        }
    }

    private static void ensureJavaLanguageSupportRegistered() {
        WorkspaceModes.initialize();

        LanguageSupports.initialize();

    }

    private static final class TestJavaInspectionRuleProvider implements JavaInspectionRuleProvider {
        private final String id;

        private TestJavaInspectionRuleProvider(String id) {
            this.id = id;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public List<JavaInspectionRule> rules() {
            return List.of(new TestJavaInspectionRule());
        }
    }

    private static final class TestJavaInspectionRule implements JavaInspectionRule {
        @Override
        public String id() {
            return PLUGIN_RULE_ID;
        }

        @Override
        public SemanticDiagnostic.Severity defaultSeverity() {
            return SemanticDiagnostic.Severity.WARNING;
        }

        @Override
        public String messageTemplate() {
            return "Plugin rule warning";
        }

        @Override
        public void evaluate(JavaRuleContext context, JavaInspectionRuleReporter reporter) {
            reporter.reportMessage(context.syntaxTree().root(), "Plugin rule warning");
        }
    }

    private record TestProject(Path path) implements Project {
        @Override
        public Path getPath() {
            return path;
        }

        @Override
        public String getAlias() {
            return path.getFileName() == null ? path.toString() : path.getFileName().toString();
        }

        @Override
        public void setAlias(String alias) {
            throw unsupported();
        }

        @Override
        public boolean hasFacet(FacetType<?> type) {
            return false;
        }

        @Override
        public <D> Optional<Facet<D>> getFacet(FacetType<D> type) {
            return Optional.empty();
        }

        @Override
        public void open(Stage stage) {
            throw unsupported();
        }

        @Override
        public void close() {
            throw unsupported();
        }

        @Override
        public String getId() {
            return getPathString();
        }

        @Override
        public long getLastOpened() {
            return 0L;
        }

        @Override
        public void setLastOpened(long timestamp) {
            throw unsupported();
        }

        @Override
        public List<Facet<?>> getFacets() {
            return List.of();
        }

        @Override
        public CompletableFuture<Runnable> build(JDK jdk, Consumer<String> output, Consumer<String> error) {
            throw unsupported();
        }

        @Override
        public String getDescription() {
            return "";
        }

        @Override
        public void setDescription(String description) {
            throw unsupported();
        }

        @Override
        public License getLicense() {
            throw unsupported();
        }

        @Override
        public void setLicense(License license) {
            throw unsupported();
        }

        @Override
        public GitManager getGitManager() {
            throw unsupported();
        }

        @Override
        public RunConfigurationManager getRunConfigManager() {
            throw unsupported();
        }

        @Override
        public DebuggingManager getDebuggingManager() {
            throw unsupported();
        }

        @Override
        public RunSessionManager getRunSessions() {
            throw unsupported();
        }

        @Override
        public ProjectDataStore getDataStore() {
            throw unsupported();
        }

        @Override
        public GradleManager getGradleManager() {
            throw unsupported();
        }

        @Override
        public Image getIcon() {
            throw unsupported();
        }

        @Override
        public void setIcon(Image icon) {
            throw unsupported();
        }

        @Override
        public JsonObject toJson() {
            throw unsupported();
        }

        @Override
        public void fromJson(JsonObject json) {
            throw unsupported();
        }

        private static UnsupportedOperationException unsupported() {
            return new UnsupportedOperationException("Test project only exposes the project path.");
        }
    }
}
