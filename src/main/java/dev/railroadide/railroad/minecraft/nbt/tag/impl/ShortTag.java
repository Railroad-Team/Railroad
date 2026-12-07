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
 * An NBT tag containing a 16-bit signed integer.
 *
 * @param value numeric payload
 */
public record ShortTag(short value) implements NbtTag {
    /**
     * Reads a 16-bit signed integer from the tag payload.
     *
     * @param reader positioned at the start of the payload
     * @return the decoded short tag
     */
    public static ShortTag readFromNbt(NbtReader reader) {
        return new ShortTag(reader.readShort());
    }

    @Override
    public @NotNull String toString() {
        return "ShortTag(" + value + ")";
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-attribute-s.png");
    }

    @Override
    public Node render() {
        return NbtTag.defaultRender(String.valueOf(value), "nbt-short");
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        builder.append(value).append("s");
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeShort(value);
    }
}
