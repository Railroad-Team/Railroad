package dev.railroadide.railroad.minecraft.nbt.snbt;

import dev.railroadide.railroad.minecraft.nbt.*;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.settings.Settings;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class SnbtParserTest {
    @Test
    public void parsesTheAllTagsFixtureLikeTheBinaryFile() throws IOException {
        CompoundTag binaryRoot = assertInstanceOf(CompoundTag.class,
            NbtParser.parse(fixture("all_tags.uncompressed.nbt")));
        NbtTag snbt = SnbtParser.parse(new String(fixture("all_tags.snbt"), StandardCharsets.UTF_8));

        assertSameTree(binaryRoot.entries().get("Level"), snbt, "Level");
    }

    @Test
    public void parsesWrittenSnbtBackToTheSameTree() throws IOException {
        CompoundTag binaryRoot = assertInstanceOf(CompoundTag.class,
            NbtParser.parse(fixture("all_tags.uncompressed.nbt")));
        NbtTag level = binaryRoot.entries().get("Level");
        for (boolean prettyPrint : new boolean[]{false, true}) {
            var snbt = new StringBuilder();
            level.writeSnbt(snbt, 0, new SnbtFormat(prettyPrint));
            assertSameTree(level, SnbtParser.parse(snbt.toString()), "Level");
        }
    }

    @Test
    public void parsesEveryNumericSuffix() {
        assertEquals(new ByteTag((byte) 1), SnbtParser.parse("1b"));
        assertEquals(new ByteTag((byte) 1), SnbtParser.parse("1B"));
        assertEquals(new ShortTag((short) 2), SnbtParser.parse("2s"));
        assertEquals(new ShortTag((short) 2), SnbtParser.parse("2S"));
        assertEquals(new IntTag(3), SnbtParser.parse("3"));
        assertEquals(new LongTag(4), SnbtParser.parse("4L"));
        assertEquals(new LongTag(4), SnbtParser.parse("4l"));
        assertEquals(new FloatTag(5.5f), SnbtParser.parse("5.5f"));
        assertEquals(new FloatTag(5.5f), SnbtParser.parse("5.5F"));
        assertEquals(new DoubleTag(6.5), SnbtParser.parse("6.5d"));
        assertEquals(new DoubleTag(6.5), SnbtParser.parse("6.5D"));
        assertEquals(new DoubleTag(7.5), SnbtParser.parse("7.5"));
    }

    @Test
    public void parsesNumbersAtTheirLimits() {
        assertEquals(new ByteTag(Byte.MAX_VALUE), SnbtParser.parse("127b"));
        assertEquals(new ByteTag(Byte.MIN_VALUE), SnbtParser.parse("-128b"));
        assertEquals(new ShortTag(Short.MAX_VALUE), SnbtParser.parse("32767s"));
        assertEquals(new ShortTag(Short.MIN_VALUE), SnbtParser.parse("-32768s"));
        assertEquals(new IntTag(Integer.MAX_VALUE), SnbtParser.parse("2147483647"));
        assertEquals(new IntTag(Integer.MIN_VALUE), SnbtParser.parse("-2147483648"));
        assertEquals(new LongTag(Long.MAX_VALUE), SnbtParser.parse("9223372036854775807L"));
        assertEquals(new LongTag(Long.MIN_VALUE), SnbtParser.parse("-9223372036854775808L"));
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
        assertEquals(new IntTag(5), SnbtParser.parse("+5"));
        assertEquals(new IntTag(-5), SnbtParser.parse("-5"));
        assertEquals(new ByteTag((byte) -5), SnbtParser.parse("-5b"));
        assertEquals(new FloatTag(1.5f), SnbtParser.parse("+1.5f"));
        assertEquals(new DoubleTag(-1.5), SnbtParser.parse("-1.5"));
    }

    @Test
    public void parsesEveryDecimalForm() {
        assertEquals(new DoubleTag(3), SnbtParser.parse("3."));
        assertEquals(new DoubleTag(0.5), SnbtParser.parse(".5"));
        assertEquals(new DoubleTag(1500), SnbtParser.parse("1.5e3"));
        assertEquals(new DoubleTag(0.015), SnbtParser.parse("1.5E-2"));
        assertEquals(new FloatTag(1000), SnbtParser.parse("1e3f"));
        assertEquals(new FloatTag(2), SnbtParser.parse("2f"));
        assertEquals(new DoubleTag(2), SnbtParser.parse("2d"));
        assertEquals(Double.doubleToRawLongBits(-0.0),
            Double.doubleToRawLongBits(assertInstanceOf(DoubleTag.class, SnbtParser.parse("-0.0")).value()));
    }

    @Test
    public void parsesNonFiniteValuesAsMinecraftWritesThem() {
        assertTrue(Float.isNaN(assertInstanceOf(FloatTag.class, SnbtParser.parse("NaNf")).value()));
        assertTrue(Double.isNaN(assertInstanceOf(DoubleTag.class, SnbtParser.parse("NaND")).value()));
        assertEquals(new FloatTag(Float.POSITIVE_INFINITY), SnbtParser.parse("Infinityf"));
        assertEquals(new FloatTag(Float.NEGATIVE_INFINITY), SnbtParser.parse("-InfinityF"));
        assertEquals(new DoubleTag(Double.POSITIVE_INFINITY), SnbtParser.parse("+Infinityd"));
        assertEquals(new DoubleTag(Double.NEGATIVE_INFINITY), SnbtParser.parse("-Infinityd"));
        for (String word : List.of("NaN", "Infinity", "nanf", "infinityd", "NaNs")) {
            assertEquals(new StringTag(word), SnbtParser.parse(word), word);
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
        for (String word : List.of("abc", "minecraft_stone", "01", "1_", "0xG", "1.5.5", "truex", "1bb", "-",
            "a.b+c-d")) {
            assertEquals(new StringTag(word), SnbtParser.parse(word), word);
        }
    }

    @Test
    public void readsBooleansAsBytes() {
        assertEquals(new ByteTag((byte) 1), SnbtParser.parse("true"));
        assertEquals(new ByteTag((byte) 0), SnbtParser.parse("false"));
        assertEquals(new ByteTag((byte) 1), SnbtParser.parse("TRUE"));
        assertEquals(new ByteTag((byte) 0), SnbtParser.parse("False"));
    }

    @Test
    public void parsesQuotedStrings() {
        assertEquals(new StringTag("hello world"), SnbtParser.parse("\"hello world\""));
        assertEquals(new StringTag("hello world"), SnbtParser.parse("'hello world'"));
        assertEquals(new StringTag(""), SnbtParser.parse("\"\""));
        assertEquals(new StringTag(""), SnbtParser.parse("''"));
        assertEquals(new StringTag("say \"hi\""), SnbtParser.parse("'say \"hi\"'"));
        assertEquals(new StringTag("it's"), SnbtParser.parse("\"it's\""));
        assertEquals(new StringTag("123"), SnbtParser.parse("\"123\""));
        assertEquals(new StringTag("true"), SnbtParser.parse("\"true\""));
        assertEquals(new StringTag("minecraft:stone"), SnbtParser.parse("\"minecraft:stone\""));
        assertEquals(new StringTag("line\nbreak"), SnbtParser.parse("\"line\nbreak\""));
    }

    @Test
    public void parsesEscapeSequences() {
        assertEquals(new StringTag("\\ \" ' \n \t \r \b \f"),
            SnbtParser.parse("\"\\\\ \\\" \\' \\n \\t \\r \\b \\f\""));
        assertEquals(new StringTag("é"), SnbtParser.parse("\"\\u00e9\""));
        assertEquals(new StringTag("é"), SnbtParser.parse("\"\\u00E9\""));
        assertEquals(new StringTag("\0"), SnbtParser.parse("\"\\u0000\""));
        assertEquals(new StringTag("😀"), SnbtParser.parse("\"\\ud83d\\ude00\""));
        assertEquals(new StringTag("'"), SnbtParser.parse("'\\''"));
    }

    @Test
    public void rejectsInvalidEscapeSequences() {
        for (String snbt : List.of("\"\\q\"", "\"\\xZ1\"", "\"\\0\"", "\"\\uZZZZ\"")) {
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
        CompoundTag compound = assertInstanceOf(CompoundTag.class, SnbtParser.parse(
            "{zebra: 1, apple: 2, \"with spaces\": 3, 'single': 4, \"\": 5, 1: 6, created-on: 7, a.b+c: 8}"));

        assertEquals(List.of("zebra", "apple", "with spaces", "single", "", "1", "created-on", "a.b+c"),
            List.copyOf(compound.entries().keySet()));
        assertEquals(new IntTag(6), compound.entries().get("1"));
    }

    @Test
    public void rejectsDuplicateKeys() {
        for (String snbt : List.of("{a: 1, a: 2}", "{a: 1, \"a\": 2}", "{'a': 1, \"a\": 1b}")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void allowsWhitespaceBetweenTokens() {
        assertEquals(new CompoundTag(Map.of()), SnbtParser.parse("{}"));
        assertEquals(new CompoundTag(Map.of()), SnbtParser.parse(" { \n } "));
        assertEquals(new CompoundTag(Map.of("a", new IntTag(1))),
            SnbtParser.parse("\n\t{\r\n  a \t:\n 1 \n}\n"));
        assertEquals(new ListTag(NbtTagType.INT.getId(), List.of(new IntTag(1), new IntTag(2))),
            SnbtParser.parse("[ 1 ,\n 2 ]"));
        assertArrayEquals(new int[]{1, 2},
            assertInstanceOf(IntArrayTag.class, SnbtParser.parse("[I; 1 ,\n 2 ]")).value());
    }

    @Test
    public void parsesListsWithTheirElementType() {
        assertEquals(new ListTag(NbtTagType.INT.getId(),
            List.of(new IntTag(1), new IntTag(2), new IntTag(3))), SnbtParser.parse("[1, 2, 3]"));
        assertEquals(new ListTag(NbtTagType.STRING.getId(),
            List.of(new StringTag("a"), new StringTag("b"))), SnbtParser.parse("[\"a\", b]"));
        assertEquals(new ListTag(NbtTagType.COMPOUND.getId(),
            List.of(new CompoundTag(Map.of()),
                new CompoundTag(Map.of("a", new ByteTag((byte) 1))))),
            SnbtParser.parse("[{}, {a: true}]"));
    }

    @Test
    public void parsesEmptyListsAsListsOfEnd() {
        assertEquals(new ListTag(NbtTagType.END.getId(), List.of()), SnbtParser.parse("[]"));
        assertEquals(new ListTag(NbtTagType.END.getId(), List.of()), SnbtParser.parse("[ \n ]"));
    }

    @Test
    public void allowsNestedListsOfDifferentElementTypes() {
        ListTag lists = assertInstanceOf(ListTag.class, SnbtParser.parse("[[1], [\"a\"], []]"));
        assertEquals(NbtTagType.LIST.getId(), lists.tagId());
        assertEquals(List.of(
            new ListTag(NbtTagType.INT.getId(), List.of(new IntTag(1))),
            new ListTag(NbtTagType.STRING.getId(), List.of(new StringTag("a"))),
            new ListTag(NbtTagType.END.getId(), List.of())), lists.entries());
    }

    @Test
    public void storesMixedListsAsMinecraftDoes() {
        ListTag list = assertInstanceOf(ListTag.class, SnbtParser.parse("[1, \"a\", {b: 2}, {\"\": 3}]"));
        assertEquals(NbtTagType.COMPOUND.getId(), list.tagId());
        assertEquals(List.of(
            new CompoundTag(Map.of("", new IntTag(1))),
            new CompoundTag(Map.of("", new StringTag("a"))),
            new CompoundTag(Map.of("b", new IntTag(2))),
            new CompoundTag(Map.of("", new CompoundTag(Map.of("", new IntTag(3)))))), list.entries());

        var written = new StringBuilder();
        list.writeSnbt(written, 0, new SnbtFormat(false));
        assertEquals(list, SnbtParser.parse(written.toString()));
        assertFalse(written.toString().startsWith("[{"), written.toString());
    }

    @Test
    public void keepsWrittenCompoundsWithAnEmptyNameInListsOfOneType() {
        NbtTag list = SnbtParser.parse("[{\"\": 1}, {\"\": 2}]");
        var written = new StringBuilder();
        list.writeSnbt(written, 0, new SnbtFormat(false));
        assertEquals(list, SnbtParser.parse(written.toString()));
    }

    @Test
    public void allowsOneTrailingComma() {
        assertEquals(SnbtParser.parse("{a: 1}"), SnbtParser.parse("{a: 1,}"));
        assertEquals(SnbtParser.parse("[1, 2]"), SnbtParser.parse("[1, 2 , ]"));
        assertArrayEquals(new byte[]{1},
            assertInstanceOf(ByteArrayTag.class, SnbtParser.parse("[B; 1b,]")).value());
        assertSyntax("{a: [1,], b: [B; 1b,],}");
    }

    @Test
    public void parsesHexadecimalAndBinaryNumbers() {
        assertEquals(new IntTag(255), SnbtParser.parse("0xFF"));
        assertEquals(new IntTag(-1), SnbtParser.parse("0xffffffff"));
        assertEquals(new IntTag(0xB), SnbtParser.parse("0Xb"));
        assertEquals(new ByteTag((byte) -1), SnbtParser.parse("0xFFub"));
        assertEquals(new ByteTag((byte) -16), SnbtParser.parse("-0x10sb"));
        assertEquals(new LongTag(-1), SnbtParser.parse("0xFFFFFFFFFFFFFFFFL"));
        assertEquals(new IntTag(5), SnbtParser.parse("0b101"));
        assertEquals(new ByteTag((byte) 5), SnbtParser.parse("0b101b"));
        assertEquals(new ByteTag((byte) 0), SnbtParser.parse("0b"));
        for (String snbt : List.of("0xFFsb", "-0x1", "0x100ub", "0x100000000", "-0b1")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void parsesNumbersWithSeparatorsAndSuffixes() {
        assertEquals(new IntTag(1_000_000), SnbtParser.parse("1_000__000"));
        assertEquals(new DoubleTag(1000.25), SnbtParser.parse("1_000.2_5"));
        assertEquals(new IntTag(7), SnbtParser.parse("7i"));
        assertEquals(new ByteTag((byte) 240), SnbtParser.parse("240ub"));
        assertEquals(new ByteTag((byte) -16), SnbtParser.parse("-16SB"));
        assertEquals(new ShortTag((short) 65535), SnbtParser.parse("65535us"));
        assertEquals(new ShortTag((short) 1), SnbtParser.parse("1ss"));
        assertEquals(new IntTag(-1), SnbtParser.parse("4294967295ui"));
        assertEquals(new DoubleTag(100_000), SnbtParser.parse("1e5"));
        for (String snbt : List.of("256ub", "-1ub", "65536us", "1e309")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void parsesEveryEscapeForm() {
        assertEquals(new StringTag("A é 😀 ☃"),
            SnbtParser.parse("\"\\x41\\s\\u00e9\\s\\U0001F600\\s\\N{Snowman}\""));
        for (String snbt : List.of("\"\\x4\"", "\"\\U00110000\"", "\"\\UFFFFFFFF\"", "\"\\N{nothing like this}\"",
            "\"\\NSnowman\"", "\"\\N{Snowman\"", "\"\\N", "\"\\N{}\"")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void convertsArrayElements() {
        assertArrayEquals(new byte[]{1, -1},
            assertInstanceOf(ByteArrayTag.class, SnbtParser.parse("[B; 1, 0xFF]")).value());
        assertArrayEquals(new int[]{1, 2, 3},
            assertInstanceOf(IntArrayTag.class, SnbtParser.parse("[I; 1b, 2s, 3i]")).value());
        assertArrayEquals(new long[]{1, 2, 3, 4},
            assertInstanceOf(LongArrayTag.class, SnbtParser.parse("[L; 1b, 2s, 3i, 4]")).value());
    }

    @Test
    public void runsOperations() {
        assertEquals(new ByteTag((byte) 1), SnbtParser.parse("bool(2.5)"));
        assertEquals(new ByteTag((byte) 0), SnbtParser.parse("bool ( false, )"));
        assertArrayEquals(new int[]{0x12345678, 0x12341234, 0x12341234, 0x56789abc}, assertInstanceOf(
            IntArrayTag.class, SnbtParser.parse("uuid(\"12345678-1234-1234-1234-123456789abc\")")).value());
        for (String snbt : List.of("bool()", "bool(1, 2)", "bool(a)", "uuid(1)", "uuid(x)", "BOOL(1)", "other(1)",
            "bool(1", "bool(,)", "1(2)", "bool(".repeat(100_000))) {
            assertParseError(snbt);
        }
    }

    @Test
    public void reportsWhereVersionDependentSyntaxIsUsed() {
        assertSyntax("{1a: 1b, b: [1, 2s], c: -1.5e3, d: 1e5f, 'e': \"\\\\ \\\" '\"}", "MIXED_LIST 2s",
            "SINGLE_QUOTES 'e'");
        assertSyntax("[0xFF, 0b11, 1_0, 7i, 1]", "HEXADECIMAL_NUMBER 0xFF", "BINARY_NUMBER 0b11",
            "DIGIT_SEPARATOR 1_0", "INTEGER_SUFFIX 7i");
        assertSyntax("[240ub, 1sb]", "INTEGER_SUFFIX 240ub", "INTEGER_SUFFIX 1sb");
        assertSyntax("[1e5, 1_0.5]", "BARE_EXPONENT 1e5", "DIGIT_SEPARATOR 1_0.5");
        assertSyntax("['a\\nb\\'\\\"', \"\\'\"]", "ESCAPE_SEQUENCE \\n", "ESCAPE_SEQUENCE \\\"",
            "SINGLE_QUOTES 'a\\nb\\'\\\"'", "ESCAPE_SEQUENCE \\'");
        assertSyntax("[[B; 1, 2b, true], [B; 0x1]]", "CONVERTED_ARRAY_ELEMENT 1", "BOOLEAN_ARRAY_ELEMENT true",
            "HEXADECIMAL_NUMBER 0x1");
        assertSyntax("[[I; 1, 2b], [I;]]", "CONVERTED_ARRAY_ELEMENT 2b");
        assertSyntax("{a: bool( 1 )}", "OPERATION bool( 1 )");
        assertSyntax("[1, a, b, 1b]", "MIXED_LIST a");
        assertSyntax("[1st, 007, -]", "NUMBER_LIKE_TEXT 1st", "NUMBER_LIKE_TEXT 007", "NUMBER_LIKE_TEXT -");
    }

    @Test
    public void readsNumbersLikeTheGivenVersion() {
        for (String number : List.of("2e3", "0xFF", "0b11", "1_000", "1_0.5", "7i", "240ub", "0x100000000")) {
            assertEquals(new StringTag(number), SnbtParser.parse(number, "1.20.1"), number);
        }

        for (String version : new String[]{"1.21.5", null}) {
            assertEquals(new DoubleTag(2000), SnbtParser.parse("2e3", version));
            assertEquals(new IntTag(255), SnbtParser.parse("0xFF", version));
        }

        for (String number : List.of("1b", "-5", "1.5e3", "2e3f", "2e3d", ".5")) {
            assertEquals(SnbtParser.parse(number), SnbtParser.parse(number, "1.20.1"), number);
        }

        assertArrayEquals(new int[]{255},
            assertInstanceOf(IntArrayTag.class, SnbtParser.parse("[I; 0xFF]", "1.20.1")).value());
        assertEquals(new ByteTag((byte) 1), SnbtParser.parse("bool(0xFF)", "1.20.1"));
    }

    @Test
    public void reportsWhichNumbersOtherVersionsReadAsText() {
        List<Boolean> text = new ArrayList<>();
        SnbtParser.parse("{a: 0xFF, b: 2e3, c: [I; 0xFF], d: bool(0xFF)}", use -> text.add(use.otherwiseText()));
        assertEquals(List.of(true, true, false, false, false), text);
    }

    @Test
    public void reportsSyntaxUsedBeforeAnError() {
        List<SnbtSyntax.Use> uses = new ArrayList<>();
        assertThrows(NbtParseException.class, () -> SnbtParser.parse("[0xFF, }", uses::add));
        assertEquals(List.of(new SnbtSyntax.Use(SnbtSyntax.HEXADECIMAL_NUMBER, 1, 5, true)), uses);
    }

    @Test
    public void parsesArrays() {
        assertArrayEquals(new byte[]{1, -2, 1, 0},
            assertInstanceOf(ByteArrayTag.class, SnbtParser.parse("[B; 1b, -2B, true, false]")).value());
        assertArrayEquals(new int[]{1, -2, Integer.MAX_VALUE},
            assertInstanceOf(IntArrayTag.class, SnbtParser.parse("[I; 1, -2, 2147483647]")).value());
        assertArrayEquals(new long[]{1, -2, Long.MIN_VALUE}, assertInstanceOf(LongArrayTag.class,
            SnbtParser.parse("[L; 1L, -2l, -9223372036854775808L]")).value());
    }

    @Test
    public void parsesEmptyArrays() {
        assertArrayEquals(new byte[0], assertInstanceOf(ByteArrayTag.class, SnbtParser.parse("[B;]")).value());
        assertArrayEquals(new int[0], assertInstanceOf(IntArrayTag.class, SnbtParser.parse("[I; ]")).value());
        assertArrayEquals(new long[0],
            assertInstanceOf(LongArrayTag.class, SnbtParser.parse("[L;\n]")).value());
    }

    @Test
    public void rejectsArrayElementsOfTheWrongType() {
        for (String snbt : List.of("[B; 1s]", "[B; 1i]", "[B; 200]", "[I; 1L]", "[I; true]", "[I; \"1\"]", "[L; 1.5]",
            "[I; [1]]", "[I; {}]", "[B; bool(1)]")) {
            assertParseError(snbt);
        }
    }

    @Test
    public void parsesAnyValueAsTheRoot() {
        assertEquals(new IntTag(5), SnbtParser.parse("5"));
        assertEquals(new StringTag("x"), SnbtParser.parse("\"x\""));
        assertEquals(new StringTag("x"), SnbtParser.parse("x"));
        assertEquals(new ListTag(NbtTagType.INT.getId(), List.of(new IntTag(1))),
            SnbtParser.parse("[1]"));
        assertInstanceOf(ByteArrayTag.class, SnbtParser.parse("[B;]"));
    }

    @Test
    public void rejectsMalformedStructure() {
        for (String snbt : List.of("", "   ", "{", "}", "[", "]", "{a: 1", "{a 1}", "{a:}", "{: 1}", "{a: 1,,}",
            "{a: 1 b: 2}", "{,}", "[1,,]", "[1 2]", "[,]", "[B; 1b,,]", "[B; ,]", "[B; 1b", "[B;", "{} {}", "1 2",
            "{a: b:c}",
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

        NbtParseException element = assertParseError("[I; 1, \"two\"]");
        assertTrue(element.getMessage().contains("line 1, column 8"), element.getMessage());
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
            "-Infinityd", "1e5", "0xFF", "0b1", "1_000", "240ub")) {
            assertTrue(SnbtParser.isNumber(number), number);
        }

        for (String word : List.of("abc", "01", "1_", "_1", "0x", "1.5.5", "true", "1bb", "-", "")) {
            assertFalse(SnbtParser.isNumber(word), word);
        }
    }

    @Test
    public void acceptsNestingUpToTheDepthLimit() {
        int maxDepth = Settings.NBT_MAX_DEPTH.getOrDefaultValue();
        NbtTag compound = SnbtParser.parse("{a:".repeat(maxDepth - 1) + "{}" + "}".repeat(maxDepth - 1));
        for (int depth = 1; depth < maxDepth; depth++) {
            compound = assertInstanceOf(CompoundTag.class, compound).entries().get("a");
        }

        assertEquals(new CompoundTag(Map.of()), compound);
        assertInstanceOf(ListTag.class, SnbtParser.parse("[".repeat(maxDepth) + "]".repeat(maxDepth)));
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

    private static void assertSyntax(String snbt, String... expected) {
        List<String> uses = new ArrayList<>();
        SnbtParser.parse(snbt, use -> uses.add(use.syntax() + " " + snbt.substring(use.start(), use.end())));
        assertEquals(List.of(expected), uses, snbt);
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
        if (expected instanceof CompoundTag expectedCompound) {
            Map<String, NbtTag> actualEntries = ((CompoundTag) actual).entries();
            assertEquals(List.copyOf(expectedCompound.entries().keySet()), List.copyOf(actualEntries.keySet()), path);
            expectedCompound.entries()
                .forEach((key, value) -> assertSameTree(value, actualEntries.get(key), path + "." + key));
        } else if (expected instanceof ListTag expectedList) {
            ListTag actualList = (ListTag) actual;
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
