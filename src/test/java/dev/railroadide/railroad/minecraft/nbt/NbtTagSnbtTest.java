package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class NbtTagSnbtTest {
    @Test
    public void writesEveryTagTypeCompactly() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        entries.put("b", new NbtTag.ByteTag((byte) 1));
        entries.put("s", new NbtTag.ShortTag((short) 2));
        entries.put("i", new NbtTag.IntTag(3));
        entries.put("l", new NbtTag.LongTag(4));
        entries.put("f", new NbtTag.FloatTag(1.5f));
        entries.put("d", new NbtTag.DoubleTag(2.5));
        entries.put("str", new NbtTag.StringTag("x"));
        entries.put("list", new NbtTag.ListTag(NbtTagType.INT.getId(), List.of(new NbtTag.IntTag(1),
            new NbtTag.IntTag(2))));
        entries.put("bytes", new NbtTag.ByteArrayTag(new byte[]{1, 2}));

        entries.put("ints", new NbtTag.IntArrayTag(new int[]{3}));

        entries.put("longs", new NbtTag.LongArrayTag(new long[]{4}));

        entries.put("c", new NbtTag.CompoundTag(Map.of()));
        entries.put("e", new NbtTag.ListTag(NbtTagType.END.getId(), List.of()));

        assertEquals("{b:1b,s:2s,i:3,l:4L,f:1.5f,d:2.5d,str:\"x\",list:[1,2],bytes:[B;1b,2b],ints:[I;3],"
            + "longs:[L;4L],c:{},e:[]}", write(new NbtTag.CompoundTag(entries), false));
    }

    @Test
    public void prettyPrintsWithTwoSpaceIndentation() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        entries.put("a", new NbtTag.IntTag(1));
        entries.put("list", new NbtTag.ListTag(NbtTagType.INT.getId(), List.of(new NbtTag.IntTag(1),
            new NbtTag.IntTag(2))));
        entries.put("arr", new NbtTag.ByteArrayTag(new byte[]{1, 2}));

        entries.put("nested", new NbtTag.CompoundTag(Map.of("x", new NbtTag.StringTag("y"))));
        entries.put("empty", new NbtTag.CompoundTag(Map.of()));
        entries.put("emptyArray", new NbtTag.IntArrayTag(new int[0]));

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
            }""", write(new NbtTag.CompoundTag(entries), true));
    }

    @Test
    public void quotesOnlyKeysThatCannotBeBare() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        entries.put("id", new NbtTag.IntTag(1));
        entries.put("created-on", new NbtTag.IntTag(2));
        entries.put("", new NbtTag.IntTag(3));
        entries.put("with space", new NbtTag.IntTag(4));
        entries.put("ключ", new NbtTag.IntTag(5));
        entries.put("minecraft:stone", new NbtTag.IntTag(6));

        assertEquals("{id:1,created-on:2,\"\":3,\"with space\":4,\"ключ\":5,\"minecraft:stone\":6}",
            write(new NbtTag.CompoundTag(entries), false));
    }

    @Test
    public void escapesStringsSoTheyParseBackUnchanged() {
        for (String value : List.of("C:\\new\\folder", "say \"hi\"", "it's", "line\nbreak\ttab\rreturn",
            "\0 nul \u0001 \u007f \b \f", "é ключ 😀", "", "\\u0041 stays literal")) {
            String snbt = write(new NbtTag.StringTag(value), false);
            assertEquals(new NbtTag.StringTag(value), SnbtParser.parse(snbt), snbt);
            assertFalse(snbt.contains("\n"), snbt);
        }
    }

    @Test
    public void escapesKeysSoTheyParseBackUnchanged() {
        Map<String, NbtTag> entries = new LinkedHashMap<>();
        for (String key : List.of("back\\slash", "quote\"d", "new\nline", "")) {
            entries.put(key, new NbtTag.StringTag(key));
        }

        var compound = new NbtTag.CompoundTag(entries);
        assertEquals(compound, SnbtParser.parse(write(compound, false)));
        assertEquals(compound, SnbtParser.parse(write(compound, true)));
    }

    @Test
    public void writesNumbersThatParseBackToTheSameValueAndType() {
        List<NbtTag> numbers = List.of(
            new NbtTag.ByteTag(Byte.MIN_VALUE), new NbtTag.ShortTag(Short.MIN_VALUE),
            new NbtTag.IntTag(Integer.MIN_VALUE), new NbtTag.LongTag(Long.MIN_VALUE),
            new NbtTag.FloatTag(1.0E10f), new NbtTag.FloatTag(Float.MIN_VALUE), new NbtTag.FloatTag(Float.MAX_VALUE),
            new NbtTag.FloatTag(-0.0f), new NbtTag.DoubleTag(1.0E-300), new NbtTag.DoubleTag(Double.MAX_VALUE),
            new NbtTag.DoubleTag(-0.0), new NbtTag.DoubleTag(0.1), new NbtTag.FloatTag(Float.NaN),
            new NbtTag.FloatTag(Float.POSITIVE_INFINITY), new NbtTag.FloatTag(Float.NEGATIVE_INFINITY),
            new NbtTag.DoubleTag(Double.NaN), new NbtTag.DoubleTag(Double.POSITIVE_INFINITY),
            new NbtTag.DoubleTag(Double.NEGATIVE_INFINITY));
        for (NbtTag number : numbers) {
            String snbt = write(number, false);
            assertEquals(number, SnbtParser.parse(snbt), snbt);
        }
    }

    private static String write(NbtTag tag, boolean prettyPrint) {
        var builder = new StringBuilder();
        tag.writeSnbt(builder, 0, prettyPrint);
        return builder.toString();
    }
}
