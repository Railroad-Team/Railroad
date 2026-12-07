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
 * An NBT array of 32-bit signed integers.
 *
 * @param value elements in encoded order
 */
public record IntArrayTag(int[] value) implements NbtContainer {
    /**
     * Reads a length-prefixed array of 32-bit signed integers.
     *
     * @param reader positioned at the element count
     * @return the decoded int array tag
     * @throws NbtParseException if the length is invalid or the elements cannot be read
     */
    public static IntArrayTag readFromNbt(NbtReader reader) {
        int length = reader.readLength(Integer.BYTES);
        int[] value = new int[length];
        for (int index = 0; index < length; index++) {
            value[index] = reader.readInt();
        }

        return new IntArrayTag(value);
    }

    @Override
    public @NotNull String toString() {
        var builder = new StringBuilder("IntArrayTag[");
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
        return NbtTag.defaultRender(String.valueOf(value.length), "nbt-int-array");
    }

    @Override
    public Map<String, NbtTag> children() {
        Map<String, NbtTag> children = new LinkedHashMap<>();
        for (int index = 0; index < value.length; index++) {
            children.put("[" + index + "]", new IntTag(value[index]));
        }

        return children;
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        builder.append("[I;");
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

            builder.append(value[index]);
        }

        builder.append("]");
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeInt(value.length);
        for (int element : value) {
            writer.writeInt(element);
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
        return type.id() == NbtTagType.INT.getId();
    }

    @Override
    public NbtTag get(int index) {
        return new IntTag(value[index]);
    }

    @Override
    public IntArrayTag set(int index, NbtTag child) {
        int[] changed = value.clone();
        changed[index] = element(child);
        return new IntArrayTag(changed);
    }

    @Override
    public IntArrayTag insert(int index, @Nullable String name, NbtTag child) {
        Objects.checkIndex(index, value.length + 1);
        int[] changed = Arrays.copyOf(value, value.length + 1);
        System.arraycopy(value, index, changed, index + 1, value.length - index);
        changed[index] = element(child);
        return new IntArrayTag(changed);
    }

    @Override
    public IntArrayTag remove(int index) {
        Objects.checkIndex(index, value.length);
        int[] changed = Arrays.copyOf(value, value.length - 1);
        System.arraycopy(value, index + 1, changed, index, changed.length - index);
        return new IntArrayTag(changed);
    }

    private static int element(NbtTag child) {
        if (child instanceof IntTag(int element))
            return element;

        throw new NbtEditException(L18n.localize("railroad.nbt.edit.type_not_accepted"));
    }
}
