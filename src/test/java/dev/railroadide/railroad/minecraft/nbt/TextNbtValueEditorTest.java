package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TextNbtValueEditorTest {
    @Test
    public void startsFromTheCurrentValue() {
        for (NbtTag tag : List.of(new ByteTag(Byte.MIN_VALUE), new ShortTag(Short.MAX_VALUE),
            new IntTag(Integer.MIN_VALUE), new LongTag(Long.MAX_VALUE), new FloatTag(0.1F), new FloatTag(Float.NaN),
            new DoubleTag(-0.0), new StringTag(" padded "), new StringTag("a\tb\r\nc\u0000 \"quoted\" \\"))) {
            assertEquals(tag, editor(tag).value());
        }
    }

    @Test
    public void parsesEnteredText() {
        assertEquals(new ByteTag((byte) -5), enter(new ByteTag((byte) 0), " -5 "));
        assertEquals(new DoubleTag(1.5), enter(new DoubleTag(0), "1.5"));
        assertEquals(new StringTag(" a "), enter(new StringTag(""), " a "));
        assertEquals(new StringTag("a\nb"), enter(new StringTag("\n"), "\"a\\nb\""));
    }

    @Test
    public void refusesTextThatDoesNotFitTheType() {
        assertThrows(NbtEditException.class, () -> enter(new ByteTag((byte) 0), "128"));
        assertThrows(NbtEditException.class, () -> enter(new ShortTag((short) 0), "-32769"));
        assertThrows(NbtEditException.class, () -> enter(new IntTag(0), "1.5"));
        assertThrows(NbtEditException.class, () -> enter(new LongTag(0), "9223372036854775808"));
        assertThrows(NbtEditException.class, () -> enter(new FloatTag(0), ""));
        assertThrows(NbtEditException.class, () -> enter(new StringTag("\n"), "\"unterminated"));
    }

    private static NbtTag enter(NbtTag tag, String text) {
        NbtValueEditor<?> editor = editor(tag);
        ((TextField) editor.node()).setText(text);
        return editor.value();
    }

    private static NbtValueEditor<?> editor(NbtTag tag) {
        return NbtTagTypeRegistry.findByTag(tag).createEditor(tag);
    }
}
