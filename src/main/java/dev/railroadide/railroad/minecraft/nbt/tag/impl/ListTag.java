package dev.railroadide.railroad.minecraft.nbt.tag.impl;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtSyntax;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtContainer;
import dev.railroadide.railroad.minecraft.nbt.NbtEditException;
import org.jspecify.annotations.Nullable;
import dev.railroadide.railroad.minecraft.nbt.io.NbtWriter;
import dev.railroadide.railroad.localization.L18n;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * An ordered list of unnamed tags sharing a single element type.
 *
 * @param tagId binary type ID shared by the elements
 * @param entries list elements in encoded order
 */
public record ListTag(byte tagId, List<NbtTag> entries) implements NbtContainer {
    /**
     * Reads the shared element type, count, and payloads of an NBT list.
     *
     * @param reader positioned at the element type ID
     * @return the decoded list with its declared element type
     * @throws NbtParseException if the list header or an element is invalid, or the nesting limit is exceeded
     */
    public static ListTag readFromNbt(NbtReader reader) {
        reader.enterNested();
        try {
            byte tagId = reader.readByte();
            NbtTagTypeDefinition<?> definition = NbtTagTypeRegistry.findByByteId(tagId);
            if (definition == null)
                throw new NbtParseException("Unknown list element type: " + tagId);

            int length = reader.readLength(1);
            if (tagId == NbtTagType.END.getId() && length > 0)
                throw new NbtParseException("List of end tags must be empty, but length is: " + length);

            List<NbtTag> entries = new ArrayList<>(length);
            for (int index = 0; index < length; index++) {
                NbtTag entry = definition.readerFunction().apply(reader);
                entries.add(entry);
            }

            return new ListTag(tagId, entries);
        } finally {
            reader.exitNested();
        }
    }

    /**
     * Creates a list of tags that have different types. Minecraft 1.21.5 and newer store these as a list of compounds,
     * wrapping each other element in a compound under an empty name.
     *
     * @param entries list elements
     * @return list of compounds holding the elements
     */
    public static ListTag mixed(List<NbtTag> entries) {
        return new ListTag(NbtTagType.COMPOUND.getId(), entries.stream()
            .map(entry -> entry instanceof CompoundTag compound && wrapped(compound) == null
                ? compound
                : new CompoundTag(Map.of("", entry)))
            .collect(Collectors.toList()));
    }

    private static @Nullable NbtTag wrapped(NbtTag entry) {
        return entry instanceof CompoundTag(Map<String, NbtTag> children) && children.size() == 1
            ? children.get("")
            : null;
    }

    /**
     * Returns the elements of a list made by {@link #mixed(List)}, or the stored elements of any other list.
     */
    private List<NbtTag> unwrappedEntries() {
        if (tagId != NbtTagType.COMPOUND.getId())
            return entries;

        List<NbtTag> unwrapped = entries.stream().map(entry -> Objects.requireNonNullElse(wrapped(entry), entry))
            .toList();
        return unwrapped.stream().map(NbtTag::getClass).distinct().count() > 1 ? unwrapped : entries;
    }

    @Override
    public @NotNull String toString() {
        var builder = new StringBuilder("ListTag<" + tagId + ">[");
        for (int index = 0; index < entries.size(); index++) {
            if (index > 0) {
                builder.append(", ");
            }

            builder.append(entries.get(index));
        }

        builder.append("]");
        return builder.toString();
    }

    @Override
    public Image icon() {
        return NbtTagIcons.get("document-list.png");
    }

    @Override
    public Node render() {
        NbtTagTypeDefinition<?> definition = NbtTagTypeRegistry.findByByteId(tagId);
        String text = entries.isEmpty() || definition == null
            ? String.valueOf(entries.size())
            : L18n.localize("railroad.nbt.viewer.list", entries.size(), definition.displayName());
        return NbtTag.defaultRender(text, "nbt-list");
    }

    @Override
    public Map<String, NbtTag> children() {
        Map<String, NbtTag> children = new LinkedHashMap<>();
        for (int index = 0; index < entries.size(); index++) {
            children.put("[" + index + "]", entries.get(index));
        }

        return children;
    }

    @Override
    public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
        List<NbtTag> elements = format.allows(SnbtSyntax.MIXED_LIST) ? unwrappedEntries() : entries;
        builder.append("[");
        if (format.prettyPrint() && !entries.isEmpty()) {
            builder.append("\n");
        }

        for (int index = 0; index < entries.size(); index++) {
            if (index > 0) {
                builder.append(",");
                if (format.prettyPrint()) {
                    builder.append("\n");
                }
            }

            if (format.prettyPrint()) {
                builder.repeat(" ", indentLevel + 2);
            }

            elements.get(index).writeSnbt(builder, indentLevel + 2, format);
        }

        if (format.prettyPrint() && !entries.isEmpty()) {
            builder.append("\n").repeat(" ", indentLevel);
        }

        builder.append("]");
    }

    @Override
    public void write(NbtWriter writer) {
        writer.writeByte(tagId);
        writer.writeInt(entries.size());
        for (NbtTag entry : entries) {
            entry.write(writer);
        }
    }

    @Override
    public int size() {
        return entries.size();
    }

    @Override
    public boolean named() {
        return false;
    }

    @Override
    public boolean accepts(NbtTagTypeDefinition<?> type) {
        return entries.isEmpty() ? type.id() != NbtTagType.END.getId() : type.id() == tagId;
    }

    @Override
    public NbtTag get(int index) {
        return entries.get(index);
    }

    @Override
    public ListTag set(int index, NbtTag child) {
        requireAccepted(child);
        List<NbtTag> changed = new ArrayList<>(entries);
        changed.set(index, child);
        return new ListTag(tagId, changed);
    }

    @Override
    public ListTag insert(int index, @Nullable String name, NbtTag child) {
        byte changedId = requireAccepted(child);
        List<NbtTag> changed = new ArrayList<>(entries);
        changed.add(index, child);
        return new ListTag(changedId, changed);
    }

    @Override
    public ListTag remove(int index) {
        List<NbtTag> changed = new ArrayList<>(entries);
        changed.remove(index);
        return new ListTag(tagId, changed);
    }

    private byte requireAccepted(NbtTag child) {
        NbtTagTypeDefinition<?> type = NbtTagTypeRegistry.findByTag(child);
        if (!accepts(type))
            throw new NbtEditException(L18n.localize("railroad.nbt.edit.type_not_accepted"));

        return type.id();
    }
}
