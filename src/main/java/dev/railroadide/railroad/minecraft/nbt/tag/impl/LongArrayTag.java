package dev.railroadide.railroad.minecraft.nbt.tag.impl;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtContainer;
import dev.railroadide.railroad.minecraft.nbt.NbtEditException;
import dev.railroadide.railroad.localization.L18n;
import org.jspecify.annotations.Nullable;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import java.util.Arrays;
import java.util.Objects;
import dev.railroadide.railroad.minecraft.nbt.io.NbtWriter;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.io.NbtReader;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTagIcons;
import javafx.scene.Node;
import javafx.scene.image.Image;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * An NBT array of 64-bit signed integers.
 *
 * @param value elements in encoded order
 */
public record LongArrayTag(long[] value) implements NbtContainer {
    /**
     * Reads a length-prefixed array of 64-bit signed integers.
     *
     * @param reader positioned at the element count
     * @return the decoded long array tag
     * @throws NbtParseException if the length is invalid or the elements cannot be read
     */
    public static LongArrayTag readFromNbt(NbtReader reader) {
        int length = reader.readLength(Long.BYTES);
        long[] value = new long[length];
        for (int index = 0; index < length; index++) {
            value[index] = reader.readLong();
        }

        return new LongArrayTag(value);
    }

    @Override
    public @NotNull String toString() {
        var builder = new StringBuilder("LongArrayTag[");
        for (int index = 0; index < value.length; index++) {
            if (index > 0) {
                builder.append(", ");
            }

            builder.append(value[index]);
        }

        builder.append("]");
        return builder.toString();
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-code.png");
    }

    @Override
    public Node render() {
        return NbtTag.defaultRender(String.valueOf(value.length), "nbt-long-array");
    }

    @Override
    public Map<String, NbtTag> children() {
        Map<String, NbtTag> children = new LinkedHashMap<>();
        for (int index = 0; index < value.length; index++) {
            children.put("[" + index + "]", new LongTag(value[index]));
        }

        return children;
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        builder.append("[L;");
        if (format.prettyPrint() && value.length > 0) {
            builder.append(" ");
        }

        for (int index = 0; index < value.length; index++) {
            if (index > 0) {
                builder.append(",");
                if (format.prettyPrint()) {
                    builder.append(" ");
                }
            }

            builder.append(value[index]).append("L");
        }

        builder.append("]");
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeInt(value.length);
        for (long element : value) {
            writer.writeLong(element);
        }
    }

    @Override
    public int size() {
        return value.length;
    }

    @Override
    public boolean named() {
        return false;
    }

    @Override
    public boolean accepts(NbtTagTypeDefinition<?> type) {
        return type.id() == NbtTagType.LONG.getId();
    }

    @Override
    public NbtTag get(int index) {
        return new LongTag(value[index]);
    }

    @Override
    public LongArrayTag set(int index, NbtTag child) {
        long[] changed = value.clone();
        changed[index] = element(child);
        return new LongArrayTag(changed);
    }

    @Override
    public LongArrayTag insert(int index, @Nullable String name, NbtTag child) {
        Objects.checkIndex(index, value.length + 1);
        long[] changed = Arrays.copyOf(value, value.length + 1);
        System.arraycopy(value, index, changed, index + 1, value.length - index);
        changed[index] = element(child);
        return new LongArrayTag(changed);
    }

    @Override
    public LongArrayTag remove(int index) {
        Objects.checkIndex(index, value.length);
        long[] changed = Arrays.copyOf(value, value.length - 1);
        System.arraycopy(value, index + 1, changed, index, changed.length - index);
        return new LongArrayTag(changed);
    }

    private static long element(NbtTag child) {
        if (child instanceof LongTag(long element))
            return element;

        throw new NbtEditException(L18n.localize("railroad.nbt.edit.type_not_accepted"));
    }
}
