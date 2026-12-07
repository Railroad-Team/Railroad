package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.ide.sst.document.api.BinaryDocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.editor.BinaryContentHost;
import dev.railroadide.railroad.ide.ui.editor.EditorFileBacking;
import dev.railroadide.railroad.minecraft.nbt.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.NbtTag;
import dev.railroadide.railroad.utility.javafx.JavaFXUtils;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Holds the bytes of an NBT file for its {@link EditorFileBacking} and reports every loaded or reloaded version to a
 * {@link Listener} as a parsed tag, a parse failure or an empty file. Parsing runs in the background, and the result
 * is dropped if the content is replaced before it finishes. The backing owns saving, file watching and external-change
 * detection.
 */
public final class NbtContentHost extends BinaryContentHost {
    private final Listener listener;
    private final EditorFileBacking<byte[], BinaryDocumentSnapshot> backing;
    private volatile byte[] content = new byte[0];
    private volatile boolean loaded;

    /**
     * Creates a host and the file backing it serves. Nothing is read until {@link #load()}.
     *
     * @param documentId identity of the document
     * @param file backing file
     * @param languageId stable language identifier
     * @param listener receiver of content changes and external-change presentation requests
     */
    public NbtContentHost(DocumentId documentId, Path file, String languageId, Listener listener) {
        this.listener = Objects.requireNonNull(listener, "listener");
        backing = new EditorFileBacking<>(documentId, file, languageId, this);
    }

    /**
     * Returns the file backing whose content this host holds.
     *
     * @return file lifecycle of the NBT document
     */
    public EditorFileBacking<byte[], BinaryDocumentSnapshot> backing() {
        return backing;
    }

    /**
     * Reads the file and starts parsing its content, which is reported once parsed. A missing or unreadable file is
     * reported as empty.
     *
     * @return whether the file was read
     */
    public boolean load() {
        boolean read = backing.load(new byte[0]);
        loaded = true;
        return read;
    }

    @Override
    public byte[] content() {
        return content;
    }

    @Override
    public void replaceContent(byte[] replacement) {
        content = Objects.requireNonNull(replacement, "replacement");
        if (loaded) {
            backing.contentChanged();
        }

        if (replacement.length == 0) {
            report(replacement, listener::contentEmpty);
            return;
        }

        Thread.ofVirtual().name("railroad-nbt-parse").start(() -> report(replacement, parse(replacement)));
    }

    private Runnable parse(byte[] data) {
        try {
            NbtTag root = NbtParser.parse(data);
            return () -> listener.contentParsed(root);
        } catch (NbtParseException exception) {
            return () -> listener.contentInvalid(exception);
        }
    }

    private void report(byte[] reported, Runnable report) {
        JavaFXUtils.runOnApplicationThread(() -> {
            if (content == reported) {
                report.run();
            }
        });
    }

    @Override
    public void showExternalChange(byte[] disk) {
        listener.externalChangeShown(disk);
    }

    @Override
    public void closeExternalChange() {
        listener.externalChangeClosed();
    }

    /**
     * Receives the content of an NBT document on the JavaFX application thread.
     */
    public interface Listener {
        /**
         * Reports content that parsed successfully.
         *
         * @param root parsed root tag
         */
        void contentParsed(NbtTag root);

        /**
         * Reports content that is not valid NBT.
         *
         * @param error parse failure
         */
        void contentInvalid(NbtParseException error);

        /**
         * Reports an empty, missing or unreadable file.
         */
        void contentEmpty();

        /**
         * Asks for a presentation of disk content that conflicts with unsaved in-memory content. The presentation
         * resolves it through {@link EditorFileBacking#resolveExternalChange(boolean)}. Called again with newer disk
         * content while still shown.
         *
         * @param disk changed disk content
         */
        void externalChangeShown(byte[] disk);

        /**
         * Dismisses any presentation shown by {@link #externalChangeShown(byte[])}.
         */
        void externalChangeClosed();
    }
}
