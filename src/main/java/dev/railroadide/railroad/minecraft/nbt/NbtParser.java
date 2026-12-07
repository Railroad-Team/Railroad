package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.io.DataInputStreamNbtReader;
import dev.railroadide.railroad.minecraft.nbt.io.NbtCompression;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.Map;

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
        NbtCompression compression = NbtCompression.detect(data);
        try {
            data = compression.decompress(data);
        } catch (IOException exception) {
            throw new NbtParseException("Failed to decompress " + compression + " content", exception);
        }

        try (var input = new DataInputStream(new ByteArrayInputStream(data))) {
            var reader = new DataInputStreamNbtReader(input);
            byte rootType = reader.readUnsignedByteAsByte();
            if (rootType != NbtTagType.COMPOUND.getId())
                throw new NbtParseException("Root tag must be a compound tag, but found: " + rootType);

            NbtTagTypeDefinition<CompoundTag> compoundDefinition = NbtTagTypeRegistry
                .findByClass(CompoundTag.class);
            if (compoundDefinition == null)
                throw new NbtParseException("Compound tag type definition not found");

            String rootName = reader.readString();
            return new CompoundTag(
                Map.of(rootName, compoundDefinition.readerFunction().apply(reader)));
        } catch (Exception exception) {
            throw new NbtParseException("Failed to parse NBT data", exception);
        }
    }
}
