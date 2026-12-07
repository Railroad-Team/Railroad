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
 * An NBT tag containing a single-precision floating-point number.
 *
 * @param value numeric payload
 */
public record FloatTag(float value) implements NbtTag {
    /**
     * Reads a single-precision floating-point number from the tag payload.
     *
     * @param reader positioned at the start of the payload
     * @return the decoded float tag
     */
    public static FloatTag readFromNbt(NbtReader reader) {
        return new FloatTag(reader.readFloat());
    }

    @Override
    public @NotNull String toString() {
        return "FloatTag(" + value + ")";
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-attribute-f.png");
    }

    @Override
    public Node render() {
        return NbtTag.defaultRender(String.valueOf(value), "nbt-float");
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        builder.append(value).append("f");
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeFloat(value);
    }
}
