package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.utility.FileUtils;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Parses named binary NBT root compounds from uncompressed, gzip, or zlib data.
 */
public final class NbtParser {
    private NbtParser() {
    }

    /**
     * Decodes a binary NBT document, detecting compression from its header.
     *
     * @param data encoded document bytes
     * @return a compound mapping the root name to the decoded root compound
     * @throws NbtParseException if decompression fails or the named root compound cannot be decoded
     */
    public static NbtTag parse(byte[] data) throws NbtParseException {
        var byteStream = new ByteArrayInputStream(data);
        if (FileUtils.isGzipFile(byteStream)) {
            try {
                try (var stream = new GZIPInputStream(byteStream)) {
                    data = stream.readAllBytes();
                }
            } catch (Exception exception) {
                throw new NbtParseException("Failed to decompress GZIP content", exception);
            }
        } else if (FileUtils.isZlibFile(byteStream)) {
            try {
                try (var stream = new InflaterInputStream(byteStream)) {
                    data = stream.readAllBytes();
                }
            } catch (Exception exception) {
                throw new NbtParseException("Failed to decompress ZLIB content", exception);
            }
        }

        try (var input = new DataInputStream(new ByteArrayInputStream(data))) {
            var reader = new DataInputStreamNbtReader(input);
            byte rootType = reader.readUnsignedByteAsByte();
            if (rootType != NbtTagType.COMPOUND.getId())
                throw new NbtParseException("Root tag must be a compound tag, but found: " + rootType);

            NbtTagTypeDefinition<NbtTag.CompoundTag> compoundDefinition = NbtTagTypeRegistry
                .findByClass(NbtTag.CompoundTag.class);
            if (compoundDefinition == null)
                throw new NbtParseException("Compound tag type definition not found");

            String rootName = reader.readString();
            return new NbtTag.CompoundTag(
                Map.of(rootName, compoundDefinition.readerFunction().apply(reader)));
        } catch (Exception exception) {
            throw new NbtParseException("Failed to parse NBT data", exception);
        }
    }
}
