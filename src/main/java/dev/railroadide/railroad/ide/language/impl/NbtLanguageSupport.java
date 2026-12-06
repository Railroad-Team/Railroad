package dev.railroadide.railroad.ide.language.impl;

import dev.railroadide.railroad.ide.language.BaseBinaryLanguageSupport;
import dev.railroadide.railroad.ide.language.EditorOpenView;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageMatcher;
import dev.railroadide.railroad.ide.ui.NbtContentHost;
import dev.railroadide.railroad.ide.ui.NbtViewerPane;
import dev.railroadide.railroad.minecraft.nbt.NbtTagType;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.utility.FileUtils;

import java.nio.file.Path;

/**
 * Opens binary NBT documents in the tree viewer, including gzip- and zlib-compressed files.
 */
public class NbtLanguageSupport extends BaseBinaryLanguageSupport {
    /**
     * Shared language support instance with the built-in NBT tag types registered.
     */
    public static final NbtLanguageSupport INSTANCE = new NbtLanguageSupport();

    /**
     * Configures the binary NBT editor and registers the built-in tag readers.
     *
     * @throws IllegalArgumentException if a built-in tag identifier or binary ID is already registered
     */
    public NbtLanguageSupport() {
        super("nbt", "NBT", "nbt", "dat");
        NbtTagType.registerDefaults();
    }

    @Override
    public LanguageMatcher matcher() {
        return LanguageMatcher.content(input -> {
            Path path = input.path();
            if (FileUtils.isGzipFile(path) || FileUtils.isZlibFile(path))
                return true;

            byte[] prefix = input.prefix();
            return prefix.length >= 2 && prefix[0] == 0x0A && prefix[1] == 0x00;
        });
    }

    @Override
    public EditorOpenView open(Project project, DocumentId documentId, Path file) {
        var pane = new NbtViewerPane();
        var host = new NbtContentHost(documentId, file, languageId(), pane);
        pane.setReloadAction(() -> host.backing().resolveExternalChange(true));
        host.load();
        host.backing().startWatching();
        return EditorOpenView.ofFileEditor(pane, host.backing(), languageId());
    }
}
