package dev.railroadide.railroad.ide.ui.editor;

import dev.railroadide.railroad.ide.sst.document.api.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * Persists raw bytes for an {@link EditorFileBacking}, leaving only the in-memory content and the presentation of
 * external changes to binary editors. Content arrays are treated as immutable once passed to or returned from the
 * host.
 */
public abstract class BinaryContentHost implements EditorFileBacking.Host<byte[], BinaryDocumentSnapshot> {
    @Override
    public byte[] read(Path path) throws IOException {
        return Files.readAllBytes(path);
    }

    @Override
    public byte[] write(Path path, byte[] content) throws IOException {
        Files.write(path, content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        return content;
    }

    @Override
    public boolean same(byte[] first, byte[] second) {
        return Arrays.equals(first, second);
    }

    @Override
    public BinaryDocumentSnapshot snapshot(
        DocumentId id,
        DocumentUri uri,
        DocumentVersion version,
        String languageId,
        byte[] content
    ) {
        return new BinaryDocumentSnapshot(id, uri, version, languageId, DocumentOrigin.original(uri), content);
    }

    @Override
    public BinaryDocumentSnapshot revise(BinaryDocumentSnapshot snapshot, DocumentVersion version, byte[] content) {
        return new BinaryDocumentSnapshot(snapshot.id(), snapshot.uri(), version, snapshot.languageId(),
            snapshot.origin(), content);
    }

    @Override
    public BinaryDocumentSnapshot cast(DocumentSnapshot snapshot) {
        return snapshot instanceof BinaryDocumentSnapshot binary ? binary : null;
    }

    @Override
    public byte[] content(BinaryDocumentSnapshot snapshot) {
        return snapshot.copyBytes();
    }
}
