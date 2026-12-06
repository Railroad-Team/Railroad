package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.AppResources;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import org.jetbrains.annotations.NotNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A Named Binary Tag value that can expose children, render in the NBT viewer, and write SNBT.
 */
public interface NbtTag {
    /**
     * Supplies the icon shown beside this tag in the NBT tree.
     *
     * @return the tag icon, or {@code null} if the tag has none
     */
    default @Nullable Image icon() {
        return null;
    }

    /**
     * Builds the node used to show this tag's value in the NBT tree.
     *
     * @return the value node, or {@code null} if the tag has no custom rendering
     */
    default @Nullable Node render() {
        return null;
    }

    /**
     * Appends the string representation of this tag to the destination.
     *
     * @param builder destination for the SNBT text
     * @param indentLevel number of spaces at the current nesting level
     * @param prettyPrint whether to include whitespace for readability
     */
    default void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
        builder.append(this);
    }

    /**
     * Returns the tags shown beneath this tag, keyed by a label that is unique among them, in display order.
     *
     * @return child tags by label, empty for tags without children
     */
    default Map<String, NbtTag> children() {
        return Map.of();
    }

    private static Node defaultRender(String text, String className) {
        var label = new Label(text);
        label.getStyleClass().add(className);
        return label;
    }

    private static void writeSnbtKey(StringBuilder builder, String key) {
        if (!key.isEmpty() && key.chars().allMatch(character -> SnbtParser.isBareCharacter((char) character))) {
            builder.append(key);
        } else {
            writeSnbtString(builder, key);
        }
    }

    private static void writeSnbtString(StringBuilder builder, String value) {
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> builder.append("\\\"");
                case '\\' -> builder.append("\\\\");
                case '\n' -> builder.append("\\n");
                case '\r' -> builder.append("\\r");
                case '\t' -> builder.append("\\t");
                case '\b' -> builder.append("\\b");
                case '\f' -> builder.append("\\f");
                default -> {
                    if (Character.isISOControl(character)) {
                        builder.append(String.format("\\u%04x", (int) character));
                    } else {
                        builder.append(character);
                    }
                }
            }
        }

        builder.append('"');
    }

    /**
     * Marks the end of a binary compound and carries no payload.
     */
    record EndTag() implements NbtTag {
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
    }

    /**
     * An NBT tag containing an 8-bit signed integer.
     *
     * @param value numeric payload
     */
    record ByteTag(byte value) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-attribute-b.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value), "nbt-byte");
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append(value).append("b");
        }
    }

    /**
     * An NBT tag containing a 16-bit signed integer.
     *
     * @param value numeric payload
     */
    record ShortTag(short value) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-attribute-s.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value), "nbt-short");
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append(value).append("s");
        }
    }

    /**
     * An NBT tag containing a 32-bit signed integer.
     *
     * @param value numeric payload
     */
    record IntTag(int value) implements NbtTag {
        /**
         * Reads a 32-bit signed integer from the tag payload.
         *
         * @param reader positioned at the start of the payload
         * @return the decoded int tag
         */
        public static IntTag readFromNbt(NbtReader reader) {
            return new IntTag(reader.readInt());
        }

        @Override
        public @NotNull String toString() {
            return "IntTag(" + value + ")";
        }

        @Override
        public Image icon() {
            return new Image(AppResources.getResource("images/nbt/document-attribute-i.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value), "nbt-int");
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append(value);
        }
    }

    /**
     * An NBT tag containing a 64-bit signed integer.
     *
     * @param value numeric payload
     */
    record LongTag(long value) implements NbtTag {
        /**
         * Reads a 64-bit signed integer from the tag payload.
         *
         * @param reader positioned at the start of the payload
         * @return the decoded long tag
         */
        public static LongTag readFromNbt(NbtReader reader) {
            return new LongTag(reader.readLong());
        }

        @Override
        public @NotNull String toString() {
            return "LongTag(" + value + ")";
        }

        @Override
        public Image icon() {
            return new Image(AppResources.getResource("images/nbt/document-attribute-l.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value), "nbt-long");
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append(value).append("L");
        }
    }

    /**
     * An NBT tag containing a single-precision floating-point number.
     *
     * @param value numeric payload
     */
    record FloatTag(float value) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-attribute-f.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value), "nbt-float");
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append(value).append("f");
        }
    }

    /**
     * An NBT tag containing a double-precision floating-point number.
     *
     * @param value numeric payload
     */
    record DoubleTag(double value) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-attribute-d.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value), "nbt-double");
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append(value).append("d");
        }
    }

    /**
     * An NBT array of signed bytes.
     *
     * @param value elements in encoded order
     */
    record ByteArrayTag(byte[] value) implements NbtTag {
        /**
         * Reads a length-prefixed array of signed bytes.
         *
         * @param reader positioned at the element count
         * @return the decoded byte array tag
         * @throws NbtParseException if the length is invalid or the elements cannot be read
         */
        public static ByteArrayTag readFromNbt(NbtReader reader) {
            int length = reader.readLength(Byte.BYTES);
            byte[] value = new byte[length];
            for (int index = 0; index < length; index++) {
                value[index] = reader.readByte();
            }

            return new ByteArrayTag(value);
        }

        @Override
        public @NotNull String toString() {
            var builder = new StringBuilder("ByteArrayTag[");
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
            return new Image(AppResources.getResource("images/nbt/document-binary.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value.length), "nbt-byte-array");
        }

        @Override
        public Map<String, NbtTag> children() {
            Map<String, NbtTag> children = new LinkedHashMap<>();
            for (int index = 0; index < value.length; index++) {
                children.put("[" + index + "]", new ByteTag(value[index]));
            }

            return children;
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append("[B;");
            if (prettyPrint && value.length > 0) {
                builder.append(" ");
            }

            for (int index = 0; index < value.length; index++) {
                if (index > 0) {
                    builder.append(",");
                    if (prettyPrint) {
                        builder.append(" ");
                    }
                }

                builder.append(value[index]).append("b");
            }

            builder.append("]");
        }
    }

    /**
     * An NBT tag containing a string.
     *
     * @param value decoded string contents
     */
    record StringTag(String value) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-text.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(value, "nbt-string");
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            writeSnbtString(builder, value);
        }
    }

    /**
     * An ordered list of unnamed tags sharing a single element type.
     *
     * @param tagId binary type ID shared by the elements
     * @param entries list elements in encoded order
     */
    record ListTag(byte tagId, List<NbtTag> entries) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-list.png").toExternalForm());
        }

        @Override
        public Node render() {
            NbtTagTypeDefinition<?> definition = NbtTagTypeRegistry.findByByteId(tagId);
            String typeName = definition != null ? definition.name() : "Unknown";
            return defaultRender(entries.size() + " entries of type " + typeName, "nbt-list");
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
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append("[");
            if (prettyPrint && !entries.isEmpty()) {
                builder.append("\n");
            }

            for (int index = 0; index < entries.size(); index++) {
                if (index > 0) {
                    builder.append(",");
                    if (prettyPrint) {
                        builder.append("\n");
                    }
                }

                if (prettyPrint) {
                    builder.repeat(" ", indentLevel + 2);
                }

                entries.get(index).writeSnbt(builder, indentLevel + 2, prettyPrint);
            }

            if (prettyPrint && !entries.isEmpty()) {
                builder.append("\n").repeat(" ", indentLevel);
            }

            builder.append("]");
        }
    }

    /**
     * A collection of named tags whose values may have different types.
     *
     * @param entries child tags keyed by name
     */
    record CompoundTag(Map<String, NbtTag> entries) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-block.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(entries.size()), "nbt-compound");
        }

        @Override
        public Map<String, NbtTag> children() {
            return entries;
        }

        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append("{");
            if (prettyPrint && !entries.isEmpty()) {
                builder.append("\n");
            }

            int index = 0;
            for (Map.Entry<String, NbtTag> entry : entries.entrySet()) {
                if (index > 0) {
                    builder.append(",");
                    if (prettyPrint) {
                        builder.append("\n");
                    }
                }

                if (prettyPrint) {
                    builder.repeat(" ", indentLevel + 2);
                }

                writeSnbtKey(builder, entry.getKey());
                builder.append(prettyPrint ? ": " : ":");
                entry.getValue().writeSnbt(builder, indentLevel + 2, prettyPrint);
                index++;
            }

            if (prettyPrint && !entries.isEmpty()) {
                builder.append("\n").repeat(" ", indentLevel);
            }

            builder.append("}");
        }
    }

    /**
     * An NBT array of 32-bit signed integers.
     *
     * @param value elements in encoded order
     */
    record IntArrayTag(int[] value) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-code.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value.length), "nbt-int-array");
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
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append("[I;");
            if (prettyPrint && value.length > 0) {
                builder.append(" ");
            }

            for (int index = 0; index < value.length; index++) {
                if (index > 0) {
                    builder.append(",");
                    if (prettyPrint) {
                        builder.append(" ");
                    }
                }

                builder.append(value[index]);
            }

            builder.append("]");
        }
    }

    /**
     * An NBT array of 64-bit signed integers.
     *
     * @param value elements in encoded order
     */
    record LongArrayTag(long[] value) implements NbtTag {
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
            return new Image(AppResources.getResource("images/nbt/document-code.png").toExternalForm());
        }

        @Override
        public Node render() {
            return defaultRender(String.valueOf(value.length), "nbt-long-array");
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
        public void writeSnbt(StringBuilder builder, int indentLevel, boolean prettyPrint) {
            builder.append("[L;");
            if (prettyPrint && value.length > 0) {
                builder.append(" ");
            }

            for (int index = 0; index < value.length; index++) {
                if (index > 0) {
                    builder.append(",");
                    if (prettyPrint) {
                        builder.append(" ");
                    }
                }

                builder.append(value[index]).append("L");
            }

            builder.append("]");
        }
    }
}
