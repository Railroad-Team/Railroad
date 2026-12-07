package dev.railroadide.railroad.minecraft.nbt.tag.impl;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtContainer;
import dev.railroadide.railroad.minecraft.nbt.NbtEditException;
import dev.railroadide.railroad.localization.L18n;
import org.jspecify.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import dev.railroadide.railroad.minecraft.nbt.io.NbtWriter;
import dev.railroadide.railroad.minecraft.nbt.io.NbtReader;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTagIcons;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;
import javafx.scene.Node;
import javafx.scene.image.Image;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A collection of named tags whose values may have different types.
 *
 * @param entries child tags keyed by name
 */
public record CompoundTag(Map<String, NbtTag> entries) implements NbtContainer {
    /**
     * Reads named child tags up to and including the compound's end marker.
     *
     * @param reader positioned at the first child type ID or the end marker
     * @return the decoded compound with children in input order
     * @throws NbtParseException if a name is repeated, an entry is invalid, or the nesting limit is exceeded
     */
    public static CompoundTag readFromNbt(NbtReader reader) {
        reader.enterNested();
        try {
            Map<String, NbtTag> entries = new LinkedHashMap<>();
            while (true) {
                byte tagId = reader.readByte();
                if (tagId == NbtTagType.END.getId())
                    break;

                NbtTagTypeDefinition<?> definition = NbtTagTypeRegistry.findByByteId(tagId);
                if (definition == null)
                    throw new NbtParseException("Unknown compound entry type: " + tagId);

                String name = reader.readString();
                if (entries.containsKey(name))
                    throw new NbtParseException("Duplicate compound entry name: " + name);

                NbtTag value = definition.readerFunction().apply(reader);
                entries.put(name, value);
            }

            return new CompoundTag(entries);
        } finally {
            reader.exitNested();
        }
    }

    @Override
    public @NotNull String toString() {
        var builder = new StringBuilder("CompoundTag{");
        int index = 0;
        for (Map.Entry<String, NbtTag> entry : entries.entrySet()) {
            if (index > 0) {
                builder.append(", ");
            }

            builder.append(entry.getKey()).append(": ").append(entry.getValue());
            index++;
        }

        builder.append("}");
        return builder.toString();
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-block.png");
    }

    @Override
    public Node render() {
        return NbtTag.defaultRender(String.valueOf(entries.size()), "nbt-compound");
    }

    @Override
    public Map<String, NbtTag> children() {
        return entries;
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        builder.append("{");
        if (format.prettyPrint() && !entries.isEmpty()) {
            builder.append("\n");
        }

        int index = 0;
        for (Map.Entry<String, NbtTag> entry : entries.entrySet()) {
            if (index > 0) {
                builder.append(",");
                if (format.prettyPrint()) {
                    builder.append("\n");
                }
            }

            if (format.prettyPrint()) {
                builder.repeat(" ", indentLevel + 2);
            }

            NbtTag.writeSnbtKey(builder, entry.getKey(), format);
            builder.append(format.prettyPrint() ? ": " : ":");
            entry.getValue().writeSnbt(builder, indentLevel + 2, format);
            index++;
        }

        if (format.prettyPrint() && !entries.isEmpty()) {
            builder.append("\n").repeat(" ", indentLevel);
        }

        builder.append("}");
    }

    @Override
    public void write(NbtWriter writer) {
        for (Map.Entry<String, NbtTag> entry : entries.entrySet()) {
            writer.writeByte(NbtTagTypeRegistry.findByTag(entry.getValue()).id());
            writer.writeString(entry.getKey());
            entry.getValue().write(writer);
        }

        writer.writeByte(NbtTagType.END.getId());
    }

    @Override
    public int size() {
        return entries.size();
    }

    @Override
    public boolean named() {
        return true;
    }

    @Override
    public boolean accepts(NbtTagTypeDefinition<?> type) {
        return type.id() != NbtTagType.END.getId();
    }

    @Override
    public NbtTag get(int index) {
        return entry(index).getValue();
    }

    @Override
    public CompoundTag set(int index, NbtTag child) {
        requireAccepted(child);
        Map<String, NbtTag> changed = new LinkedHashMap<>(entries);
        changed.put(entry(index).getKey(), child);
        return new CompoundTag(changed);
    }

    @Override
    public CompoundTag insert(int index, @Nullable String name, NbtTag child) {
        Objects.requireNonNull(name, "name");
        requireAccepted(child);
        requireUnused(name);
        List<Map.Entry<String, NbtTag>> changed = new ArrayList<>(entries.entrySet());
        changed.add(index, Map.entry(name, child));
        return of(changed);
    }

    @Override
    public CompoundTag remove(int index) {
        Map<String, NbtTag> changed = new LinkedHashMap<>(entries);
        changed.remove(entry(index).getKey());
        return new CompoundTag(changed);
    }

    @Override
    public CompoundTag rename(int index, String name) {
        Map.Entry<String, NbtTag> renamed = entry(index);
        if (renamed.getKey().equals(name))
            return this;

        requireUnused(name);
        List<Map.Entry<String, NbtTag>> changed = new ArrayList<>(entries.entrySet());
        changed.set(index, Map.entry(name, renamed.getValue()));
        return of(changed);
    }

    private Map.Entry<String, NbtTag> entry(int index) {
        Objects.checkIndex(index, entries.size());
        return entries.entrySet().stream().skip(index).findFirst().orElseThrow();
    }

    private void requireAccepted(NbtTag child) {
        if (!accepts(NbtTagTypeRegistry.findByTag(child)))
            throw new NbtEditException(L18n.localize("railroad.nbt.edit.type_not_accepted"));
    }

    private void requireUnused(String name) {
        if (entries.containsKey(name))
            throw new NbtEditException(L18n.localize("railroad.nbt.edit.duplicate_name", name));
    }

    private static CompoundTag of(List<Map.Entry<String, NbtTag>> entries) {
        Map<String, NbtTag> changed = new LinkedHashMap<>();
        entries.forEach(entry -> changed.put(entry.getKey(), entry.getValue()));
        return new CompoundTag(changed);
    }
}
