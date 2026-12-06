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

public interface NbtTag {
    default @Nullable Image icon() {
        return null;
    }

    default @Nullable Node render() {
        return null;
    }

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

    record EndTag() implements NbtTag {
        public static EndTag readFromNbt() {
            return new EndTag();
        }

        @Override
        public @NotNull String toString() {
            return "EndTag";
        }
    }

    record ByteTag(byte value) implements NbtTag {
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

    record ShortTag(short value) implements NbtTag {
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

    record IntTag(int value) implements NbtTag {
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

    record LongTag(long value) implements NbtTag {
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

    record FloatTag(float value) implements NbtTag {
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

    record DoubleTag(double value) implements NbtTag {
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

    record ByteArrayTag(byte[] value) implements NbtTag {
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

    record StringTag(String value) implements NbtTag {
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

    record ListTag(byte tagId, List<NbtTag> entries) implements NbtTag {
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

    record CompoundTag(Map<String, NbtTag> entries) implements NbtTag {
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

    record IntArrayTag(int[] value) implements NbtTag {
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

    record LongArrayTag(long[] value) implements NbtTag {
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
