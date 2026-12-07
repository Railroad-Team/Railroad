package dev.railroadide.railroad.ide.language.impl;

import dev.railroadide.railroad.ide.language.BaseBinaryLanguageSupport;
import dev.railroadide.railroad.ide.language.EditorOpenView;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageMatcher;
import dev.railroadide.railroad.ide.ui.ModuleVersionTracker;
import dev.railroadide.railroad.ide.ui.NbtContentHost;
import dev.railroadide.railroad.ide.ui.NbtViewerPane;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.utility.FileUtils;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Opens binary NBT documents in the tree editor, including gzip- and zlib-compressed files.
 */
public class NbtLanguageSupport extends BaseBinaryLanguageSupport {
    /**
     * Shared language support instance.
     */
    public static final NbtLanguageSupport INSTANCE = new NbtLanguageSupport();

    /**
     * Configures the binary NBT editor for the file extensions Minecraft uses for NBT.
     */
    public NbtLanguageSupport() {
        super("nbt", "NBT", "nbt", "dat", "dat_old", "schem", "schematic", "litematic");
    }

    /**
     * Matches content that starts with an uncompressed root compound, whatever the file is called. Gzip and zlib
     * content is only matched for NBT file extensions, since most compressed files are not NBT.
     */
    @Override
    public LanguageMatcher matcher() {
        return LanguageMatcher.content(input -> {
            byte[] prefix = input.prefix();
            if (FileUtils.isGzipData(prefix) || FileUtils.isZlibData(prefix))
                return fileExtensions().contains(extension(input.path()));

            return prefix.length >= 2 && prefix[0] == 0x0A && prefix[1] == 0x00;
        });
    }

    private static String extension(Path path) {
        Path fileName = path.getFileName();
        String name = fileName == null ? "" : fileName.toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    @Override
    public EditorOpenView open(Project project, DocumentId documentId, Path file) {
        var pane = new NbtViewerPane();
        var host = new NbtContentHost(documentId, file, languageId(), pane);
        var version = new ModuleVersionTracker(project, file, () -> {
        });

        pane.setTargetVersion(version::version);
        pane.setHost(host);
        host.load();
        host.backing().startWatching();
        return EditorOpenView.ofFileEditor(pane, host.backing(), languageId(), version::rebind, version::close);
    }
}
