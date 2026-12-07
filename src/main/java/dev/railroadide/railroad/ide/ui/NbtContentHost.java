package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.Railroad;
import javafx.application.Platform;
import org.jspecify.annotations.Nullable;
import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.NbtEditException;
import dev.railroadide.railroad.minecraft.nbt.NbtSerializer;
import dev.railroadide.railroad.ide.sst.document.api.BinaryDocumentSnapshot;
import dev.railroadide.railroad.ide.sst.document.api.DocumentId;
import dev.railroadide.railroad.ide.ui.editor.BinaryContentHost;
import dev.railroadide.railroad.ide.ui.editor.EditorFileBacking;
import dev.railroadide.railroad.minecraft.nbt.io.NbtCompression;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.utility.javafx.JavaFXUtils;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Holds the uncompressed bytes of an NBT file for its {@link EditorFileBacking} and reports every loaded or reloaded
 * version to a
 * {@link Listener} as a parsed tag, a parse failure or an empty file. Parsing runs in the background, and the result
 * is dropped if the content is replaced before it finishes. Saving compresses the file the way it was read. The backing
 * owns saving, file watching and external-change
 * detection.
 */
public final class NbtContentHost extends BinaryContentHost {
    private final Listener listener;
    private final EditorFileBacking<byte[], BinaryDocumentSnapshot> backing;
    private volatile byte[] content = new byte[0];
    private volatile boolean loaded;
    private volatile NbtCompression compression = NbtCompression.NONE;
    private volatile byte[] reportedContent = content;
    private volatile @Nullable NbtTag editedDocument;
    private boolean encoding;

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

    /**
     * Replaces the content with an edited document and marks it unsaved. The document is encoded in the background, or
     * as soon as its bytes are needed. Call on the JavaFX application thread. The listener is not notified.
     *
     * @param document edited document in the form reported to {@link Listener#contentParsed(NbtTag)}
     * @throws NbtEditException if newer content is still being parsed
     */
    public void edit(NbtTag document) throws NbtEditException {
        synchronized (this) {
            if (content != reportedContent)
                throw new NbtEditException(L18n.localize("railroad.nbt.edit.reloading"));

            editedDocument = Objects.requireNonNull(document, "document");
        }

        backing.contentChanging();
        encodeInBackground();
    }

    private void encodeInBackground() {
        NbtTag document = editedDocument;
        if (encoding || document == null)
            return;

        encoding = true;
        Thread.ofVirtual().name("railroad-nbt-encode").start(() -> {
            byte[] encoded = null;
            try {
                encoded = NbtSerializer.serialize(document);
            } catch (RuntimeException exception) {
                Railroad.LOGGER.error("Failed to encode {}", backing.getFilePath(), exception);
            }

            byte[] result = encoded;
            Platform.runLater(() -> {
                encoding = false;
                if (editedDocument != null && editedDocument != document) {
                    encodeInBackground();
                } else if (result != null) {
                    adopt(document, result);
                    backing.finishContentChange();
                }
            });
        });
    }

    private synchronized void adopt(NbtTag document, byte[] encoded) {
        if (editedDocument == document) {
            content = encoded;
            reportedContent = encoded;
            editedDocument = null;
        }
    }

    @Override
    public synchronized byte[] content() {
        if (editedDocument != null) {
            adopt(editedDocument, NbtSerializer.serialize(editedDocument));
        }

        return content;
    }

    @Override
    public void beforeSave() {
        if (Platform.isFxApplicationThread()) {
            listener.beforeSave();
        }
    }

    @Override
    public void replaceContent(byte[] replacement) {
        synchronized (this) {
            content = Objects.requireNonNull(replacement, "replacement");
            editedDocument = null;
        }

        if (loaded) {
            backing.contentChanged();
        }

        if (replacement.length == 0) {
            report(replacement, listener::contentEmpty);
            return;
        }

        Thread.ofVirtual().name("railroad-nbt-parse").start(() -> report(replacement, parse(replacement)));
    }

    @Override
    public byte[] read(Path path) throws IOException {
        byte[] disk = super.read(path);
        NbtCompression detected = NbtCompression.detect(disk);
        try {
            byte[] decompressed = detected.decompress(disk);
            if (disk.length > 0) {
                compression = detected;
            }

            return decompressed;
        } catch (IOException _) {
            return disk;
        }
    }

    @Override
    public byte[] write(Path path, byte[] content) throws IOException {
        super.write(path, compression.compress(content));
        return content;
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
                reportedContent = reported;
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
         * Called before an explicit save, so input that is still being entered can be applied.
         */
        default void beforeSave() {
        }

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
