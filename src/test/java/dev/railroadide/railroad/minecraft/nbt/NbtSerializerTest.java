package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtWriteException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class NbtSerializerTest {
    @Test
    public void writesBackExactlyTheBytesThatWereParsed() throws IOException {
        byte[] original;
        try (InputStream input = NbtSerializerTest.class.getResourceAsStream("/nbt/all_tags.uncompressed.nbt")) {
            original = input.readAllBytes();
        }

        assertArrayEquals(original, NbtSerializer.serialize(NbtParser.parse(original)));
    }

    @Test
    public void keepsTheBitsOfUnusualNumbers() {
        float nan = Float.intBitsToFloat(0x7FC01234);
        CompoundTag parsed = roundTrip(Map.of("nan", new FloatTag(nan), "zero", new DoubleTag(-0.0)));
        assertEquals(0x7FC01234, Float.floatToRawIntBits(((FloatTag) parsed.entries().get("nan")).value()));
        assertEquals(new DoubleTag(-0.0), parsed.entries().get("zero"));
    }

    @Test
    public void acceptsStringsUpToTheFormatLimit() {
        var longest = new StringTag("a".repeat(65535));
        assertEquals(longest, roundTrip(Map.of("text", longest)).entries().get("text"));
        assertThrows(NbtWriteException.class, () -> roundTrip(Map.of("text", new StringTag("a".repeat(65536)))));
        assertThrows(NbtWriteException.class, () -> roundTrip(Map.of("a".repeat(65536), new StringTag(""))));
    }

    @Test
    public void refusesDocumentsWithoutASingleRootCompound() {
        assertThrows(NbtWriteException.class, () -> NbtSerializer.serialize(new CompoundTag(Map.of())));
        assertThrows(NbtWriteException.class,
            () -> NbtSerializer.serialize(new CompoundTag(Map.of("", new StringTag("")))));
    }

    private static CompoundTag roundTrip(Map<String, NbtTag> entries) {
        CompoundTag parsed = (CompoundTag) NbtParser.parse(
            NbtSerializer.serialize(new CompoundTag(Map.of("root", new CompoundTag(entries)))));
        return (CompoundTag) parsed.entries().get("root");
    }
}
