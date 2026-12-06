package dev.railroadide.railroad.minecraft.nbt.snbt;

import dev.railroadide.railroad.minecraft.nbt.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.NbtTagType;
import dev.railroadide.railroad.settings.Settings;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class SnbtParserTest {
    @Test
    public void parsesTheAllTagsFixtureLikeTheBinaryFile() throws IOException {
        NbtTag.CompoundTag binaryRoot = assertInstanceOf(NbtTag.CompoundTag.class,
            NbtParser.parse(fixture("all_tags.uncompressed.nbt")));
        NbtTag snbt = SnbtParser.parse(new String(fixture("all_tags.snbt"), StandardCharsets.UTF_8));

        assertSameTree(binaryRoot.entries().get("Level"), snbt, "Level");
    }

    @Test
    public void parsesWrittenSnbtBackToTheSameTree() throws IOException {
        NbtTag.CompoundTag binaryRoot = assertInstanceOf(NbtTag.CompoundTag.class,
            NbtParser.parse(fixture("all_tags.uncompressed.nbt")));
        NbtTag level = binaryRoot.entries().get("Level");
        for (boolean prettyPrint : new boolean[]{false, true}) {
            var snbt = new StringBuilder();
            level.writeSnbt(snbt, 0, prettyPrint);
            assertSameTree(level, SnbtParser.parse(snbt.toString()), "Level");
        }
    }

    @Test
    public void parsesEveryNumericSuffix() {
        assertEquals(new NbtTag.ByteTag((byte) 1), SnbtParser.parse("1b"));
        assertEquals(new NbtTag.ByteTag((byte) 1), SnbtParser.parse("1B"));
        assertEquals(new NbtTag.ShortTag((short) 2), SnbtParser.parse("2s"));
        assertEquals(new NbtTag.ShortTag((short) 2), SnbtParser.parse("2S"));
        assertEquals(new NbtTag.IntTag(3), SnbtParser.parse("3"));
        assertEquals(new NbtTag.LongTag(4), SnbtParser.parse("4L"));
        assertEquals(new NbtTag.LongTag(4), SnbtParser.parse("4l"));
        assertEquals(new NbtTag.FloatTag(5.5f), SnbtParser.parse("5.5f"));
        assertEquals(new NbtTag.FloatTag(5.5f), SnbtParser.parse("5.5F"));
        assertEquals(new NbtTag.DoubleTag(6.5), SnbtParser.parse("6.5d"));
        assertEquals(new NbtTag.DoubleTag(6.5), SnbtParser.parse("6.5D"));
        assertEquals(new NbtTag.DoubleTag(7.5), SnbtParser.parse("7.5"));
    }

    @Test
    public void parsesNumbersAtTheirLimits() {
        assertEquals(new NbtTag.ByteTag(Byte.MAX_VALUE), SnbtParser.parse("127b"));
        assertEquals(new NbtTag.ByteTag(Byte.MIN_VALUE), SnbtParser.parse("-128b"));
        assertEquals(new NbtTag.ShortTag(Short.MAX_VALUE), SnbtParser.parse("32767s"));
        assertEquals(new NbtTag.ShortTag(Short.MIN_VALUE), SnbtParser.parse("-32768s"));
        assertEquals(new NbtTag.IntTag(Integer.MAX_VALUE), SnbtParser.parse("2147483647"));
        assertEquals(new NbtTag.IntTag(Integer.MIN_VALUE), SnbtParser.parse("-2147483648"));
        assertEquals(new NbtTag.LongTag(Long.MAX_VALUE), SnbtParser.parse("9223372036854775807L"));
        assertEquals(new NbtTag.LongTag(Long.MIN_VALUE), SnbtParser.parse("-9223372036854775808L"));
    }

    @Test
    public void rejectsNumbersOutOfRange() {
        for (String snbt : List.of("128b", "-129b", "32768s", "-32769s", "2147483648", "-2147483649",
            "9223372036854775808L", "-9223372036854775809L")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void parsesSignedNumbers() {
        assertEquals(new NbtTag.IntTag(5), SnbtParser.parse("+5"));
        assertEquals(new NbtTag.IntTag(-5), SnbtParser.parse("-5"));
        assertEquals(new NbtTag.ByteTag((byte) -5), SnbtParser.parse("-5b"));
        assertEquals(new NbtTag.FloatTag(1.5f), SnbtParser.parse("+1.5f"));
        assertEquals(new NbtTag.DoubleTag(-1.5), SnbtParser.parse("-1.5"));
    }

    @Test
    public void parsesEveryDecimalForm() {
        assertEquals(new NbtTag.DoubleTag(3), SnbtParser.parse("3."));
        assertEquals(new NbtTag.DoubleTag(0.5), SnbtParser.parse(".5"));
        assertEquals(new NbtTag.DoubleTag(1500), SnbtParser.parse("1.5e3"));
        assertEquals(new NbtTag.DoubleTag(0.015), SnbtParser.parse("1.5E-2"));
        assertEquals(new NbtTag.FloatTag(1000), SnbtParser.parse("1e3f"));
        assertEquals(new NbtTag.FloatTag(2), SnbtParser.parse("2f"));
        assertEquals(new NbtTag.DoubleTag(2), SnbtParser.parse("2d"));
        assertEquals(Double.doubleToRawLongBits(-0.0),
            Double.doubleToRawLongBits(assertInstanceOf(NbtTag.DoubleTag.class, SnbtParser.parse("-0.0")).value()));
    }

    @Test
    public void parsesNonFiniteValuesAsMinecraftWritesThem() {
        assertTrue(Float.isNaN(assertInstanceOf(NbtTag.FloatTag.class, SnbtParser.parse("NaNf")).value()));
        assertTrue(Double.isNaN(assertInstanceOf(NbtTag.DoubleTag.class, SnbtParser.parse("NaND")).value()));
        assertEquals(new NbtTag.FloatTag(Float.POSITIVE_INFINITY), SnbtParser.parse("Infinityf"));
        assertEquals(new NbtTag.FloatTag(Float.NEGATIVE_INFINITY), SnbtParser.parse("-InfinityF"));
        assertEquals(new NbtTag.DoubleTag(Double.POSITIVE_INFINITY), SnbtParser.parse("+Infinityd"));
        assertEquals(new NbtTag.DoubleTag(Double.NEGATIVE_INFINITY), SnbtParser.parse("-Infinityd"));
        for (String word : List.of("NaN", "Infinity", "nanf", "infinityd", "NaNs")) {
            assertEquals(new NbtTag.StringTag(word), SnbtParser.parse(word), word);
        }
    }

    @Test
    public void rejectsInfiniteFloatingPointValues() {
        for (String snbt : List.of("1e39f", "-1e39f", "1.0e309", "1e309d", "-1e309d")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void readsNonNumericBareWordsAsStrings() {
        for (String word : List.of("abc", "minecraft_stone", "01", "1e5", "1.5.5", "truex", "1bb", "-", "a.b+c-d")) {
            assertEquals(new NbtTag.StringTag(word), SnbtParser.parse(word), word);
        }
    }

    @Test
    public void readsBooleansAsBytes() {
        assertEquals(new NbtTag.ByteTag((byte) 1), SnbtParser.parse("true"));
        assertEquals(new NbtTag.ByteTag((byte) 0), SnbtParser.parse("false"));
        assertEquals(new NbtTag.ByteTag((byte) 1), SnbtParser.parse("TRUE"));
        assertEquals(new NbtTag.ByteTag((byte) 0), SnbtParser.parse("False"));
    }

    @Test
    public void parsesQuotedStrings() {
        assertEquals(new NbtTag.StringTag("hello world"), SnbtParser.parse("\"hello world\""));
        assertEquals(new NbtTag.StringTag("hello world"), SnbtParser.parse("'hello world'"));
        assertEquals(new NbtTag.StringTag(""), SnbtParser.parse("\"\""));
        assertEquals(new NbtTag.StringTag(""), SnbtParser.parse("''"));
        assertEquals(new NbtTag.StringTag("say \"hi\""), SnbtParser.parse("'say \"hi\"'"));
        assertEquals(new NbtTag.StringTag("it's"), SnbtParser.parse("\"it's\""));
        assertEquals(new NbtTag.StringTag("123"), SnbtParser.parse("\"123\""));
        assertEquals(new NbtTag.StringTag("true"), SnbtParser.parse("\"true\""));
        assertEquals(new NbtTag.StringTag("minecraft:stone"), SnbtParser.parse("\"minecraft:stone\""));
        assertEquals(new NbtTag.StringTag("line\nbreak"), SnbtParser.parse("\"line\nbreak\""));
    }

    @Test
    public void parsesEscapeSequences() {
        assertEquals(new NbtTag.StringTag("\\ \" ' \n \t \r \b \f"),
            SnbtParser.parse("\"\\\\ \\\" \\' \\n \\t \\r \\b \\f\""));
        assertEquals(new NbtTag.StringTag("é"), SnbtParser.parse("\"\\u00e9\""));
        assertEquals(new NbtTag.StringTag("é"), SnbtParser.parse("\"\\u00E9\""));
        assertEquals(new NbtTag.StringTag("\0"), SnbtParser.parse("\"\\u0000\""));
        assertEquals(new NbtTag.StringTag("😀"), SnbtParser.parse("\"\\ud83d\\ude00\""));
        assertEquals(new NbtTag.StringTag("'"), SnbtParser.parse("'\\''"));
    }

    @Test
    public void rejectsInvalidEscapeSequences() {
        for (String snbt : List.of("\"\\q\"", "\"\\x41\"", "\"\\0\"", "\"\\uZZZZ\"")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void rejectsIncompleteUnicodeEscapes() {
        for (String snbt : List.of("\"\\u12\"", "\"\\u123\"", "\"\\u12", "\"\\u")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void rejectsSignedUnicodeEscapes() {
        for (String snbt : List.of("\"\\u+041\"", "\"\\u-001\"")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void rejectsUnterminatedStrings() {
        for (String snbt : List.of("\"abc", "'abc", "\"abc'", "\"abc\\\"", "\"abc\\")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void parsesCompoundKeysInOrder() {
        NbtTag.CompoundTag compound = assertInstanceOf(NbtTag.CompoundTag.class, SnbtParser.parse(
            "{zebra: 1, apple: 2, \"with spaces\": 3, 'single': 4, \"\": 5, 1: 6, created-on: 7, a.b+c: 8}"));

        assertEquals(List.of("zebra", "apple", "with spaces", "single", "", "1", "created-on", "a.b+c"),
            List.copyOf(compound.entries().keySet()));
        assertEquals(new NbtTag.IntTag(6), compound.entries().get("1"));
    }

    @Test
    public void rejectsDuplicateKeys() {
        for (String snbt : List.of("{a: 1, a: 2}", "{a: 1, \"a\": 2}", "{'a': 1, \"a\": 1b}")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void allowsWhitespaceBetweenTokens() {
        assertEquals(new NbtTag.CompoundTag(Map.of()), SnbtParser.parse("{}"));
        assertEquals(new NbtTag.CompoundTag(Map.of()), SnbtParser.parse(" { \n } "));
        assertEquals(new NbtTag.CompoundTag(Map.of("a", new NbtTag.IntTag(1))),
            SnbtParser.parse("\n\t{\r\n  a \t:\n 1 \n}\n"));
        assertEquals(new NbtTag.ListTag(NbtTagType.INT.getId(), List.of(new NbtTag.IntTag(1), new NbtTag.IntTag(2))),
            SnbtParser.parse("[ 1 ,\n 2 ]"));
        assertArrayEquals(new int[]{1, 2},
            assertInstanceOf(NbtTag.IntArrayTag.class, SnbtParser.parse("[I; 1 ,\n 2 ]")).value());
    }

    @Test
    public void parsesListsWithTheirElementType() {
        assertEquals(new NbtTag.ListTag(NbtTagType.INT.getId(),
            List.of(new NbtTag.IntTag(1), new NbtTag.IntTag(2), new NbtTag.IntTag(3))), SnbtParser.parse("[1, 2, 3]"));
        assertEquals(new NbtTag.ListTag(NbtTagType.STRING.getId(),
            List.of(new NbtTag.StringTag("a"), new NbtTag.StringTag("b"))), SnbtParser.parse("[\"a\", b]"));
        assertEquals(new NbtTag.ListTag(NbtTagType.COMPOUND.getId(),
            List.of(new NbtTag.CompoundTag(Map.of()),
                new NbtTag.CompoundTag(Map.of("a", new NbtTag.ByteTag((byte) 1))))),
            SnbtParser.parse("[{}, {a: true}]"));
    }

    @Test
    public void parsesEmptyListsAsListsOfEnd() {
        assertEquals(new NbtTag.ListTag(NbtTagType.END.getId(), List.of()), SnbtParser.parse("[]"));
        assertEquals(new NbtTag.ListTag(NbtTagType.END.getId(), List.of()), SnbtParser.parse("[ \n ]"));
    }

    @Test
    public void allowsNestedListsOfDifferentElementTypes() {
        NbtTag.ListTag lists = assertInstanceOf(NbtTag.ListTag.class, SnbtParser.parse("[[1], [\"a\"], []]"));
        assertEquals(NbtTagType.LIST.getId(), lists.tagId());
        assertEquals(List.of(
            new NbtTag.ListTag(NbtTagType.INT.getId(), List.of(new NbtTag.IntTag(1))),
            new NbtTag.ListTag(NbtTagType.STRING.getId(), List.of(new NbtTag.StringTag("a"))),
            new NbtTag.ListTag(NbtTagType.END.getId(), List.of())), lists.entries());
    }

    @Test
    public void rejectsListsOfMixedTypes() {
        for (String snbt : List.of("[1, 1b]", "[1, \"a\"]", "[1, 1L]", "[1.5f, 1.5]", "[{}, []]", "[[B;], [I;]]",
            "[true, 1]")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void parsesArrays() {
        assertArrayEquals(new byte[]{1, -2, 1, 0},
            assertInstanceOf(NbtTag.ByteArrayTag.class, SnbtParser.parse("[B; 1b, -2B, true, false]")).value());
        assertArrayEquals(new int[]{1, -2, Integer.MAX_VALUE},
            assertInstanceOf(NbtTag.IntArrayTag.class, SnbtParser.parse("[I; 1, -2, 2147483647]")).value());
        assertArrayEquals(new long[]{1, -2, Long.MIN_VALUE}, assertInstanceOf(NbtTag.LongArrayTag.class,
            SnbtParser.parse("[L; 1L, -2l, -9223372036854775808L]")).value());
    }

    @Test
    public void parsesEmptyArrays() {
        assertArrayEquals(new byte[0], assertInstanceOf(NbtTag.ByteArrayTag.class, SnbtParser.parse("[B;]")).value());
        assertArrayEquals(new int[0], assertInstanceOf(NbtTag.IntArrayTag.class, SnbtParser.parse("[I; ]")).value());
        assertArrayEquals(new long[0],
            assertInstanceOf(NbtTag.LongArrayTag.class, SnbtParser.parse("[L;\n]")).value());
    }

    @Test
    public void rejectsArrayElementsOfTheWrongType() {
        for (String snbt : List.of("[B; 1]", "[B; 1b, 2]", "[B; 1s]", "[I; 1L]", "[I; 1b]", "[I; \"1\"]", "[L; 1]",
            "[L; 1.5]", "[I; [1]]", "[I; {}]")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void parsesAnyValueAsTheRoot() {
        assertEquals(new NbtTag.IntTag(5), SnbtParser.parse("5"));
        assertEquals(new NbtTag.StringTag("x"), SnbtParser.parse("\"x\""));
        assertEquals(new NbtTag.StringTag("x"), SnbtParser.parse("x"));
        assertEquals(new NbtTag.ListTag(NbtTagType.INT.getId(), List.of(new NbtTag.IntTag(1))),
            SnbtParser.parse("[1]"));
        assertInstanceOf(NbtTag.ByteArrayTag.class, SnbtParser.parse("[B;]"));
    }

    @Test
    public void rejectsMalformedStructure() {
        for (String snbt : List.of("", "   ", "{", "}", "[", "]", "{a: 1", "{a 1}", "{a:}", "{: 1}", "{a: 1,}",
            "{a: 1 b: 2}", "{,}", "[1,]", "[1 2]", "[,]", "[B; 1b,]", "[B; 1b", "[B;", "{} {}", "1 2", "{a: b:c}",
            "{a: 1}}", "[1]]", ",", ":", "{a: minecraft:stone}")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void reportsTheLineAndColumnOfErrors() {
        NbtParseException duplicate = assertParseError("{\n  a: 1,\n  a: 2\n}");
        assertTrue(duplicate.getMessage().contains("line 3, column 3"), duplicate.getMessage());

        NbtParseException unterminated = assertParseError("{\n  a: \"abc");
        assertTrue(unterminated.getMessage().contains("line 2, column 6"), unterminated.getMessage());

        NbtParseException mixed = assertParseError("[1, 2, \"three\"]");
        assertTrue(mixed.getMessage().contains("line 1, column 8"), mixed.getMessage());
    }

    @Test
    public void reportsTheOffsetAndReasonOfErrors() {
        SnbtParseException duplicate = assertInstanceOf(SnbtParseException.class, assertParseError("{a: 1, a: 2}"));
        assertEquals(7, duplicate.offset());
        assertEquals("Duplicate key 'a' in compound tag", duplicate.reason());
        assertTrue(duplicate.getMessage().startsWith(duplicate.reason() + " at line 1, column 8"),
            duplicate.getMessage());

        SnbtParseException atEnd = assertInstanceOf(SnbtParseException.class, assertParseError("{a: 1"));
        assertEquals(5, atEnd.offset());

        SnbtParseException trailing = assertInstanceOf(SnbtParseException.class, assertParseError("{} x"));
        assertEquals(3, trailing.offset());
    }

    @Test
    public void recognisesNumbersTheSameWayItParsesThem() {
        for (String number : List.of("1b", "2S", "3", "-4L", "5.5f", "6D", ".5", "3.", "1.5e3", "+7", "128b", "NaNf",
            "-Infinityd")) {
            assertTrue(SnbtParser.isNumber(number), number);
        }

        for (String word : List.of("abc", "01", "1e5", "1.5.5", "true", "1bb", "-", "")) {
            assertFalse(SnbtParser.isNumber(word), word);
        }
    }

    @Test
    public void acceptsNestingUpToTheDepthLimit() {
        int maxDepth = Settings.NBT_MAX_DEPTH.getOrDefaultValue();
        NbtTag compound = SnbtParser.parse("{a:".repeat(maxDepth - 1) + "{}" + "}".repeat(maxDepth - 1));
        for (int depth = 1; depth < maxDepth; depth++) {
            compound = assertInstanceOf(NbtTag.CompoundTag.class, compound).entries().get("a");
        }

        assertEquals(new NbtTag.CompoundTag(Map.of()), compound);
        assertInstanceOf(NbtTag.ListTag.class, SnbtParser.parse("[".repeat(maxDepth) + "]".repeat(maxDepth)));
    }

    @Test
    public void rejectsNestingBeyondTheDepthLimit() {
        int maxDepth = Settings.NBT_MAX_DEPTH.getOrDefaultValue();
        assertParseError("{a:".repeat(maxDepth) + "{}" + "}".repeat(maxDepth));
        assertParseError("[".repeat(maxDepth + 1) + "]".repeat(maxDepth + 1));
    }

    @Test
    public void rejectsNestingThatWouldOverflowTheStack() {
        assertParseError("[".repeat(100_000));
        assertParseError("{a:".repeat(100_000));
    }

    private static NbtParseException assertParseError(String snbt) {
        return assertThrows(NbtParseException.class, () -> SnbtParser.parse(snbt), snbt);
    }

    /**
     * Compares two tag trees, including compound key order. SNBT cannot express the element type of an empty list,
     * so empty lists only need to match in being empty.
     */
    private static void assertSameTree(NbtTag expected, NbtTag actual, String path) {
        assertNotNull(actual, path);
        assertEquals(expected.getClass(), actual.getClass(), path);
        if (expected instanceof NbtTag.CompoundTag expectedCompound) {
            Map<String, NbtTag> actualEntries = ((NbtTag.CompoundTag) actual).entries();
            assertEquals(List.copyOf(expectedCompound.entries().keySet()), List.copyOf(actualEntries.keySet()), path);
            expectedCompound.entries()
                .forEach((key, value) -> assertSameTree(value, actualEntries.get(key), path + "." + key));
        } else if (expected instanceof NbtTag.ListTag expectedList) {
            NbtTag.ListTag actualList = (NbtTag.ListTag) actual;
            assertEquals(expectedList.entries().size(), actualList.entries().size(), path);
            if (!expectedList.entries().isEmpty()) {
                assertEquals(expectedList.tagId(), actualList.tagId(), path);
            }

            for (int index = 0; index < expectedList.entries().size(); index++) {
                assertSameTree(expectedList.entries().get(index), actualList.entries().get(index),
                    path + "[" + index + "]");
            }
        } else {
            assertEquals(expected.toString(), actual.toString(), path);
        }
    }

    private static byte[] fixture(String name) throws IOException {
        try (InputStream input = SnbtParserTest.class.getResourceAsStream("/nbt/" + name)) {
            assertNotNull(input, name);
            return input.readAllBytes();
        }
    }
}
