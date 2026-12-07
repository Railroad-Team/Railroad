package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class NbtTagSnbtTest {
    @Test
    public void writesEveryTagTypeCompactly() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        entries.put("b", new ByteTag((byte) 1));
        entries.put("s", new ShortTag((short) 2));
        entries.put("i", new IntTag(3));
        entries.put("l", new LongTag(4));
        entries.put("f", new FloatTag(1.5f));
        entries.put("d", new DoubleTag(2.5));
        entries.put("str", new StringTag("x"));
        entries.put("list", new ListTag(NbtTagType.INT.getId(), List.of(new IntTag(1),
            new IntTag(2))));
        entries.put("bytes", new ByteArrayTag(new byte[]{1, 2}));

        entries.put("ints", new IntArrayTag(new int[]{3}));

        entries.put("longs", new LongArrayTag(new long[]{4}));

        entries.put("c", new CompoundTag(Map.of()));
        entries.put("e", new ListTag(NbtTagType.END.getId(), List.of()));

        assertEquals("{b:1b,s:2s,i:3,l:4L,f:1.5f,d:2.5d,str:\"x\",list:[1,2],bytes:[B;1b,2b],ints:[I;3],"
            + "longs:[L;4L],c:{},e:[]}", write(new CompoundTag(entries), false));
    }

    @Test
    public void prettyPrintsWithTwoSpaceIndentation() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        entries.put("a", new IntTag(1));
        entries.put("list", new ListTag(NbtTagType.INT.getId(), List.of(new IntTag(1),
            new IntTag(2))));
        entries.put("arr", new ByteArrayTag(new byte[]{1, 2}));

        entries.put("nested", new CompoundTag(Map.of("x", new StringTag("y"))));
        entries.put("empty", new CompoundTag(Map.of()));
        entries.put("emptyArray", new IntArrayTag(new int[0]));

        assertEquals("""
            {
              a: 1,
              list: [
                1,
                2
              ],
              arr: [B; 1b, 2b],
              nested: {
                x: "y"
              },
              empty: {},
              emptyArray: [I;]
            }""", write(new CompoundTag(entries), true));
    }

    @Test
    public void quotesOnlyKeysThatCannotBeBare() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        entries.put("id", new IntTag(1));
        entries.put("created-on", new IntTag(2));
        entries.put("", new IntTag(3));
        entries.put("with space", new IntTag(4));
        entries.put("ключ", new IntTag(5));
        entries.put("minecraft:stone", new IntTag(6));

        assertEquals("{id:1,created-on:2,\"\":3,\"with space\":4,\"ключ\":5,\"minecraft:stone\":6}",
            write(new CompoundTag(entries), false));
    }

    @Test
    public void escapesStringsSoTheyParseBackUnchanged() {
        for (String value : List.of("C:\\new\\folder", "say \"hi\"", "it's", "line\nbreak\ttab\rreturn",
            "\0 nul \u0001 \u007f \b \f", "é ключ 😀", "", "\\u0041 stays literal")) {
            String snbt = write(new StringTag(value), false);
            assertEquals(new StringTag(value), SnbtParser.parse(snbt), snbt);
            assertFalse(snbt.contains("\n"), snbt);
        }
    }

    @Test
    public void writesTextThatTheVersionCanRead() {
        var tag = new CompoundTag(Map.of("new\nline", new StringTag("a\n\t\"\\")));
        var old = new StringBuilder();
        tag.writeSnbt(old, 0, new SnbtFormat(false, "1.20.1"));
        assertEquals("{\"new\nline\":\"a\n\t\\\"\\\\\"}", old.toString());
        assertEquals(tag, SnbtParser.parse(old.toString(), use -> fail(use.toString())));

        var current = new StringBuilder();
        tag.writeSnbt(current, 0, new SnbtFormat(false, "1.21.5"));
        assertEquals(write(tag, false), current.toString());
    }

    @Test
    public void keepsTheStoredFormOfMixedListsForOlderVersions() {
        NbtTag list = SnbtParser.parse("[1, a]");
        assertEquals("[1,\"a\"]", write(list, false));
        var old = new StringBuilder();
        list.writeSnbt(old, 0, new SnbtFormat(false, "1.20.1"));
        assertEquals("[{\"\":1},{\"\":\"a\"}]", old.toString());
        assertEquals(list, SnbtParser.parse(old.toString(), use -> fail(use.toString())));
    }

    @Test
    public void escapesKeysSoTheyParseBackUnchanged() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        for (String key : List.of("back\\slash", "quote\"d", "new\nline", "")) {
            entries.put(key, new StringTag(key));
        }

        var compound = new CompoundTag(entries);
        assertEquals(compound, SnbtParser.parse(write(compound, false)));
        assertEquals(compound, SnbtParser.parse(write(compound, true)));
    }

    @Test
    public void writesNumbersThatParseBackToTheSameValueAndType() {
        List<NbtTag> numbers = List.of(
            new ByteTag(Byte.MIN_VALUE), new ShortTag(Short.MIN_VALUE),
            new IntTag(Integer.MIN_VALUE), new LongTag(Long.MIN_VALUE),
            new FloatTag(1.0E10f), new FloatTag(Float.MIN_VALUE), new FloatTag(Float.MAX_VALUE),
            new FloatTag(-0.0f), new DoubleTag(1.0E-300), new DoubleTag(Double.MAX_VALUE),
            new DoubleTag(-0.0), new DoubleTag(0.1), new FloatTag(Float.NaN),
            new FloatTag(Float.POSITIVE_INFINITY), new FloatTag(Float.NEGATIVE_INFINITY),
            new DoubleTag(Double.NaN), new DoubleTag(Double.POSITIVE_INFINITY),
            new DoubleTag(Double.NEGATIVE_INFINITY));
        for (NbtTag number : numbers) {
            String snbt = write(number, false);
            assertEquals(number, SnbtParser.parse(snbt), snbt);
        }
    }

    private static String write(NbtTag tag, boolean prettyPrint) {
        var builder = new StringBuilder();
        tag.writeSnbt(builder, 0, new SnbtFormat(prettyPrint));
        return builder.toString();
    }
}
