package dev.railroadide.railroad.minecraft.nbt.tag.impl;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.io.NbtWriter;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import org.jetbrains.annotations.NotNull;

/**
 * Marks the end of a binary compound and carries no payload.
 */
public record EndTag() implements NbtTag {
    /**
     * Creates an end marker without consuming any payload bytes.
     *
     * @return an end tag
     */
    public static EndTag readFromNbt() {
        return new EndTag();
    }

    @Override
    public @NotNull String toString() {
        return "EndTag";
    }

    /**
     * Always throws: an end tag only marks the end of a binary compound or the element type of an empty list, and
     * never appears as a value.
     *
     * @throws UnsupportedOperationException always
     */
    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        throw new UnsupportedOperationException("End tags have no SNBT form");
    }

    @Override
    public void write(NbtWriter writer) {
    }
}
