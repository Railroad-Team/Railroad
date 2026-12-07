package dev.railroadide.railroad.ide.language.impl;

import dev.railroadide.railroad.ide.diagnostics.SnbtDiagnosticsProvider;
import dev.railroadide.railroad.ide.language.BaseLanguageSupport;
import dev.railroadide.railroad.ide.language.EditorOpenView;
import dev.railroadide.railroad.ide.language.LanguageCapabilities;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.provider.api.CapabilityKey;
import dev.railroadide.railroad.ide.sst.provider.api.CapabilityRegistry;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageSession;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageSessionContext;
import dev.railroadide.railroad.ide.sst.provider.api.SstCapabilities;
import dev.railroadide.railroad.ide.syntaxhighlighting.SnbtSyntaxHighlighting;
import dev.railroadide.railroad.ide.ui.SnbtEditorPane;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorConfig;
import dev.railroadide.railroad.ide.ui.codeeditor.CodeEditorPane;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtTargetVersion;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import javafx.beans.property.SimpleObjectProperty;

import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;

/**
 * Provides SNBT text editing with syntax highlighting, diagnostics for the targeted Minecraft version and an optional
 * tree view.
 */
public final class SnbtLanguageSupport extends BaseLanguageSupport {
    /**
     * Creates language support for {@code .snbt} files.
     */
    public SnbtLanguageSupport() {
        super("snbt", "SNBT", Set.of("snbt"));
    }

    @Override
    public Set<CapabilityKey<?>> supportedCapabilities() {
        return Set.of(LanguageCapabilities.HIGHLIGHTING, SstCapabilities.DIAGNOSTICS);
    }

    @Override
    public LanguageSession openSession(LanguageSessionContext context) {
        Project project = context.services().find(LanguageCapabilities.PROJECT).orElse(null);
        return new LanguageSession(CapabilityRegistry.builder()
            .add(LanguageCapabilities.HIGHLIGHTING, SnbtSyntaxHighlighting::computeHighlighting)
            .add(SstCapabilities.DIAGNOSTICS, new SnbtDiagnosticsProvider(
                file -> project == null ? Optional.empty() : SnbtTargetVersion.find(project, file)))
            .build());
    }

    @Override
    public EditorOpenView open(Project project, DocumentId documentId, Path file) {
        var editor = new CodeEditorPane(project, documentId, file,
            CodeEditorConfig.fromLanguageSupport(project, file, this, null));
        var pane = new SnbtEditorPane(project, editor);
        return new EditorOpenView(pane, new SimpleObjectProperty<>(editor), editor.textEditorAccess(), languageId(),
            _ -> {
            }, pane::rebind, pane::close);
    }
}
