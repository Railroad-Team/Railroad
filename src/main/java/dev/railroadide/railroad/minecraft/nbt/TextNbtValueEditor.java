package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;
import javafx.scene.Node;
import javafx.scene.control.TextField;

import java.util.function.Function;

/**
 * Edits a tag value as a single line of text.
 *
 * @param <T> edited tag type
 */
public final class TextNbtValueEditor<T extends NbtTag> implements NbtValueEditor<T> {
    private final TextField field;
    private final Function<String, T> parser;

    /**
     * Creates an editor for the text form of a value.
     *
     * @param text current value
     * @param parser converts entered text to a tag, throwing {@link NbtEditException} if it is not valid
     */
    public TextNbtValueEditor(String text, Function<String, T> parser) {
        this.field = new TextField(text);
        this.parser = parser;
    }

    /**
     * Creates an editor for a whole number.
     *
     * @param <T> edited tag type
     * @param value current value
     * @param min smallest accepted value
     * @param max largest accepted value
     * @param factory creates a tag from an accepted value
     * @return editor that rejects text outside the range
     */
    public static <T extends NbtTag> TextNbtValueEditor<T> integer(
        long value,
        long min,
        long max,
        Function<Long, T> factory
    ) {
        return new TextNbtValueEditor<>(String.valueOf(value), text -> {
            try {
                long entered = Long.parseLong(text.strip());
                if (entered >= min && entered <= max)
                    return factory.apply(entered);
            } catch (NumberFormatException _) {
            }

            throw new NbtEditException(L18n.localize("railroad.nbt.edit.invalid_integer", min, max));
        });
    }

    /**
     * Creates an editor for a floating-point number.
     *
     * @param <T> edited tag type
     * @param text current value
     * @param parser converts text to a tag, throwing {@link NumberFormatException} if it is not a number
     * @return editor that rejects text that is not a number
     */
    public static <T extends NbtTag> TextNbtValueEditor<T> decimal(String text, Function<String, T> parser) {
        return new TextNbtValueEditor<>(text, entered -> {
            try {
                return parser.apply(entered.strip());
            } catch (NumberFormatException exception) {
                throw new NbtEditException(L18n.localize("railroad.nbt.edit.invalid_decimal"), exception);
            }
        });
    }

    /**
     * Creates an editor for a string. A string with line breaks or other control characters, which a text field would
     * drop, is edited as quoted SNBT instead.
     *
     * @param tag current value
     * @return editor for the string
     */
    public static TextNbtValueEditor<StringTag> string(StringTag tag) {
        if (tag.value().chars().noneMatch(Character::isISOControl))
            return new TextNbtValueEditor<>(tag.value(), StringTag::new);

        var snbt = new StringBuilder();
        tag.writeSnbt(snbt, 0, new SnbtFormat(false));
        return new TextNbtValueEditor<>(snbt.toString(), text -> {
            try {
                if (SnbtParser.parse(text) instanceof StringTag entered)
                    return entered;
            } catch (NbtParseException _) {
            }

            throw new NbtEditException(L18n.localize("railroad.nbt.edit.invalid_string"));
        });
    }

    @Override
    public Node node() {
        return field;
    }

    @Override
    public T value() throws NbtEditException {
        return parser.apply(field.getText());
    }
}
