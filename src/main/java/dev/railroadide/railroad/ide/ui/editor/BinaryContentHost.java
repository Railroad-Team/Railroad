package dev.railroadide.railroad.ide.ui.editor;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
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

    /**
     * Writes the content to a temporary file beside the target and then moves it into place, so an interrupted save
     * leaves the previous file intact.
     */
    @Override
    public byte[] write(Path path, byte[] content) throws IOException {
        boolean replaces = Files.exists(path);
        Path target = replaces ? path.toRealPath() : path.toAbsolutePath();
        if (replaces && !Files.isWritable(target))
            throw new AccessDeniedException(target.toString());

        Path temporary = Files.createTempFile(target.getParent(), "." + target.getFileName(), ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer buffer = ByteBuffer.wrap(content);
                while (buffer.hasRemaining()) {
                    channel.write(buffer);
                }

                channel.force(true);
            }

            if (Files.getFileStore(target.getParent()).supportsFileAttributeView(PosixFileAttributeView.class)) {
                Files.setPosixFilePermissions(temporary, replaces
                    ? Files.getPosixFilePermissions(target)
                    : PosixFilePermissions.fromString("rw-r--r--"));
            }

            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException _) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }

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
