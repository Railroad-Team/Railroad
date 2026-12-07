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
 * An NBT tag containing a double-precision floating-point number.
 *
 * @param value numeric payload
 */
public record DoubleTag(double value) implements NbtTag {
    /**
     * Reads a double-precision floating-point number from the tag payload.
     *
     * @param reader positioned at the start of the payload
     * @return the decoded double tag
     */
    public static DoubleTag readFromNbt(NbtReader reader) {
        return new DoubleTag(reader.readDouble());
    }

    @Override
    public @NotNull String toString() {
        return "DoubleTag(" + value + ")";
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-attribute-d.png");
    }

    @Override
    public Node render() {
        return NbtTag.defaultRender(String.valueOf(value), "nbt-double");
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        builder.append(value).append("d");
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeDouble(value);
    }
}
