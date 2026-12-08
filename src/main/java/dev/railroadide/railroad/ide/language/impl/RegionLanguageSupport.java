package dev.railroadide.railroad.ide.language.impl;

import dev.railroadide.railroad.ide.language.BaseBinaryLanguageSupport;
import dev.railroadide.railroad.ide.language.EditorOpenView;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.RegionViewerPane;
import dev.railroadide.railroad.ide.ui.codeeditor.TextEditorPane;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.nio.file.Path;

/**
 * Opens Minecraft region files in a read-only viewer.
 */
public class RegionLanguageSupport extends BaseBinaryLanguageSupport {
    /**
     * Shared language support instance.
     */
    public static final RegionLanguageSupport INSTANCE = new RegionLanguageSupport();

    /**
     * Configures the viewer for the region file extension.
     */
    public RegionLanguageSupport() {
        super("region", "Minecraft Region", "mca");
    }

    @Override
    public EditorOpenView open(Project project, DocumentId documentId, Path file) {
        var pane = new RegionViewerPane(project, file);
        return new EditorOpenView(
            pane,
            new ReadOnlyObjectWrapper<TextEditorPane>().getReadOnlyProperty(),
            null,
            languageId(),
            _ -> {
            },
            _ -> {
            },
            pane::close);
    }
}
