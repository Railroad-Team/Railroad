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
 * An NBT tag containing a string.
 *
 * @param value decoded string contents
 */
public record StringTag(String value) implements NbtTag {
    /**
     * Reads a length-prefixed modified UTF-8 string from the tag payload.
     *
     * @param reader positioned at the start of the payload
     * @return the decoded string tag
     */
    public static StringTag readFromNbt(NbtReader reader) {
        return new StringTag(reader.readString());
    }

    @Override
    public @NotNull String toString() {
        return "StringTag(\"" + value + "\")";
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-text.png");
    }

    @Override
    public Node render() {
        return NbtTag.defaultRender(value, "nbt-string");
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        NbtTag.writeSnbtString(builder, value, format);
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeString(value);
    }
}
