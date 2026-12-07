package dev.railroadide.railroad.minecraft.nbt.tag.impl;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.io.NbtWriter;
import dev.railroadide.railroad.minecraft.nbt.io.NbtReader;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTagIcons;
import javafx.scene.Node;
import javafx.scene.image.Image;
import org.jetbrains.annotations.NotNull;

/**
 * An NBT tag containing an 8-bit signed integer.
 *
 * @param value numeric payload
 */
public record ByteTag(byte value) implements NbtTag {
    /**
     * Reads an 8-bit signed integer from the tag payload.
     *
     * @param reader positioned at the start of the payload
     * @return the decoded byte tag
     */
    public static ByteTag readFromNbt(NbtReader reader) {
        return new ByteTag(reader.readByte());
    }

    @Override
    public @NotNull String toString() {
        return "ByteTag(" + value + ")";
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-attribute-b.png");
    }

    @Override
    public Node render() {
        return NbtTag.defaultRender(String.valueOf(value), "nbt-byte");
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        builder.append(value).append("b");
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeByte(value);
    }
}
