package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.io.DataOutputStreamNbtWriter;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtWriteException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.Map;

/**
 * Encodes named root compounds as uncompressed binary NBT. The counterpart of {@link NbtParser}.
 */
public final class NbtSerializer {
    private NbtSerializer() {
    }

    /**
     * Encodes a document in the form returned by {@link NbtParser#parse(byte[])}.
     *
     * @param document a compound whose only entry maps the root name to the root compound
     * @return uncompressed document bytes
     * @throws NbtWriteException if the document has another form or a tag in it cannot be encoded
     */
    public static byte[] serialize(NbtTag document) throws NbtWriteException {
        if (!(document instanceof CompoundTag(Map<String, NbtTag> entries)) || entries.size() != 1)
            throw new NbtWriteException("Document must be a compound with a single root tag");

        Map.Entry<String, NbtTag> root = entries.entrySet().iterator().next();
        if (!(root.getValue() instanceof CompoundTag compound))
            throw new NbtWriteException("Root tag must be a compound tag");

        var bytes = new ByteArrayOutputStream();
        var writer = new DataOutputStreamNbtWriter(new DataOutputStream(bytes));
        writer.writeByte(NbtTagType.COMPOUND.getId());
        writer.writeString(root.getKey());
        compound.write(writer);
        return bytes.toByteArray();
    }
}
