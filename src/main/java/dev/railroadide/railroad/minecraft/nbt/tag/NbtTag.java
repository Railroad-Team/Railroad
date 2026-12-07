package dev.railroadide.railroad.minecraft.nbt.tag;

import dev.railroadide.railroad.minecraft.nbt.io.NbtWriter;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtWriteException;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtSyntax;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * A Named Binary Tag value that can expose children, render in the NBT viewer, and write binary NBT and SNBT.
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
     * Appends this tag as SNBT, the text form used by commands and {@code .snbt} files. The output must be valid
     * SNBT that {@link SnbtParser} can read. SNBT only has syntax for the built-in tag types, so a tag type added by a
     * plugin writes the closest built-in form, such as a compound of its fields, and does not read back as itself.
     * <p>
     * When pretty-printing, a tag that spans several lines indents its inner lines by {@code indentLevel + 2} spaces
     * and its closing bracket by {@code indentLevel} spaces. The caller has already written the indentation before
     * the tag's first character.
     *
     * @param builder destination for the SNBT text
     * @param indentLevel number of spaces the line containing this tag is indented by
     * @param format layout and syntax to use, which must be passed on to nested tags
     */
    void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format);

    /**
     * Writes the binary payload of this tag, which the reader of its registered type must be able to read back. The
     * type
     * ID and name are written by the containing tag.
     *
     * @param writer destination for the payload
     * @throws NbtWriteException if the payload cannot be encoded
     */
    void write(NbtWriter writer) throws NbtWriteException;

    /**
     * Returns the tags shown beneath this tag, keyed by a label that is unique among them, in display order.
     *
     * @return child tags by label, empty for tags without children
     */
    default Map<String, NbtTag> children() {
        return Map.of();
    }

    /**
     * Builds a label showing a tag value.
     *
     * @param text text to show
     * @param className style class added to the label
     * @return the label
     */
    @ApiStatus.Internal
    static Node defaultRender(String text, String className) {
        var label = new Label(text);
        label.getStyleClass().add(className);
        return label;
    }

    /**
     * Appends a compound key, quoting it only when it is empty or contains characters that need quotes.
     *
     * @param builder destination for the SNBT text
     * @param key key to write
     * @param format layout and syntax to use
     */
    @ApiStatus.Internal
    static void writeSnbtKey(StringBuilder builder, String key, SnbtFormat format) {
        if (!key.isEmpty() && key.chars().allMatch(character -> SnbtParser.isBareCharacter((char) character))) {
            builder.append(key);
        } else {
            writeSnbtString(builder, key, format);
        }
    }

    /**
     * Appends a double-quoted string. Quotes and backslashes are always escaped, and control characters only when the
     * format allows {@link SnbtSyntax#ESCAPE_SEQUENCE}.
     *
     * @param builder destination for the SNBT text
     * @param value string to write
     * @param format layout and syntax to use
     */
    @ApiStatus.Internal
    static void writeSnbtString(StringBuilder builder, String value, SnbtFormat format) {
        boolean escapeControls = format.allows(SnbtSyntax.ESCAPE_SEQUENCE);
        builder.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isISOControl(character) && !escapeControls) {
                builder.append(character);
                continue;
            }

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
}
