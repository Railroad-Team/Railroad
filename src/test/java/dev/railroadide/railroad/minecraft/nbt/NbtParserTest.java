package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class NbtParserTest {
    private static final List<String> LEVEL_KEYS = List.of(
        "byteMax", "byteMin", "shortMax", "shortMin", "intMax", "intMin", "longMax", "longMin", "float", "double",
        "negativeZero", "string", "emptyString", "modifiedUtf8", "", "key with spaces", "ключ", "byteArray",
        "emptyByteArray", "intArray", "longArray", "listOfLongs", "listOfStrings", "listOfLists", "listOfCompounds",
        "listOfByteArrays", "emptyListOfEnd", "emptyListOfByte", "emptyListOfCompound", "emptyCompound",
        "nested compound test", "deep");

    @Test
    public void wrapsTheNamedRootCompound() throws IOException {
        CompoundTag root = assertInstanceOf(CompoundTag.class, parseFixture("all_tags.uncompressed.nbt"));
        assertEquals(List.of("Level"), List.copyOf(root.entries().keySet()));
        assertInstanceOf(CompoundTag.class, root.entries().get("Level"));
    }

    @Test
    public void keepsAnEmptyRootName() {
        CompoundTag root = assertInstanceOf(CompoundTag.class,
            NbtParser.parse(nbt(out -> rootCompound(out, "", body -> {
            }))));

        assertEquals(Map.of("", new CompoundTag(Map.of())), root.entries());
    }

    @Test
    public void keepsCompoundEntriesInFileOrder() throws IOException {
        assertEquals(LEVEL_KEYS, List.copyOf(level().entries().keySet()));
    }

    @Test
    public void readsNumericTagsAtTheirLimits() throws IOException {
        CompoundTag level = level();
        assertEquals(Byte.MAX_VALUE, entry(level, "byteMax", ByteTag.class).value());
        assertEquals(Byte.MIN_VALUE, entry(level, "byteMin", ByteTag.class).value());
        assertEquals(Short.MAX_VALUE, entry(level, "shortMax", ShortTag.class).value());
        assertEquals(Short.MIN_VALUE, entry(level, "shortMin", ShortTag.class).value());
        assertEquals(Integer.MAX_VALUE, entry(level, "intMax", IntTag.class).value());
        assertEquals(Integer.MIN_VALUE, entry(level, "intMin", IntTag.class).value());
        assertEquals(Long.MAX_VALUE, entry(level, "longMax", LongTag.class).value());
        assertEquals(Long.MIN_VALUE, entry(level, "longMin", LongTag.class).value());
    }

    @Test
    public void readsFloatingPointTagsExactly() throws IOException {
        CompoundTag level = level();
        assertEquals(0.49823147f, entry(level, "float", FloatTag.class).value());
        assertEquals(0.4931287132182315, entry(level, "double", DoubleTag.class).value());
        assertEquals(Double.doubleToRawLongBits(-0.0),
            Double.doubleToRawLongBits(entry(level, "negativeZero", DoubleTag.class).value()));
    }

    @Test
    public void readsSpecialFloatingPointValues() {
        CompoundTag level = parseLevel(out -> {
            namedFloat(out, "nan", Float.NaN);
            namedFloat(out, "infinity", Float.POSITIVE_INFINITY);
            out.writeByte(NbtTagType.DOUBLE.getId());
            out.writeUTF("negativeInfinity");
            out.writeDouble(Double.NEGATIVE_INFINITY);
        });

        assertTrue(Float.isNaN(entry(level, "nan", FloatTag.class).value()));
        assertEquals(Float.POSITIVE_INFINITY, entry(level, "infinity", FloatTag.class).value());
        assertEquals(Double.NEGATIVE_INFINITY, entry(level, "negativeInfinity", DoubleTag.class).value());
    }

    @Test
    public void readsStringsAsModifiedUtf8() throws IOException {
        CompoundTag level = level();
        assertEquals("HELLO WORLD THIS IS A TEST STRING ÅÄÖ!", entry(level, "string", StringTag.class).value());
        assertEquals("", entry(level, "emptyString", StringTag.class).value());
        assertEquals("null:\0 euro:€ emoji:😀", entry(level, "modifiedUtf8", StringTag.class).value());
    }

    @Test
    public void readsUnusualEntryNames() throws IOException {
        CompoundTag level = level();
        assertEquals("this tag has an empty name", entry(level, "", StringTag.class).value());
        assertEquals("quoted key", entry(level, "key with spaces", StringTag.class).value());
        assertEquals("non-ASCII key", entry(level, "ключ", StringTag.class).value());
    }

    @Test
    public void readsArrays() throws IOException {
        CompoundTag level = level();
        byte[] expectedBytes = new byte[1000];
        for (int index = 0; index < expectedBytes.length; index++) {
            expectedBytes[index] = (byte) ((index * index * 255 + index * 7) % 100);
        }

        assertArrayEquals(expectedBytes, entry(level, "byteArray", ByteArrayTag.class).value());
        assertArrayEquals(new byte[0], entry(level, "emptyByteArray", ByteArrayTag.class).value());
        assertArrayEquals(new int[]{0, 1, -1, Integer.MAX_VALUE, Integer.MIN_VALUE},
            entry(level, "intArray", IntArrayTag.class).value());
        assertArrayEquals(new long[]{0, 1, -1, Long.MAX_VALUE, Long.MIN_VALUE},
            entry(level, "longArray", LongArrayTag.class).value());
    }

    @Test
    public void readsEmptyIntAndLongArrays() {
        CompoundTag level = parseLevel(out -> {
            out.writeByte(NbtTagType.INT_ARRAY.getId());
            out.writeUTF("ints");
            out.writeInt(0);
            out.writeByte(NbtTagType.LONG_ARRAY.getId());
            out.writeUTF("longs");
            out.writeInt(0);
        });

        assertArrayEquals(new int[0], entry(level, "ints", IntArrayTag.class).value());
        assertArrayEquals(new long[0], entry(level, "longs", LongArrayTag.class).value());
    }

    @Test
    public void readsListsWithTheirElementType() throws IOException {
        CompoundTag level = level();
        ListTag longs = entry(level, "listOfLongs", ListTag.class);
        assertEquals(NbtTagType.LONG.getId(), longs.tagId());
        assertEquals(List.of(new LongTag(11), new LongTag(12), new LongTag(13),
            new LongTag(14), new LongTag(15)), longs.entries());

        ListTag strings = entry(level, "listOfStrings", ListTag.class);
        assertEquals(NbtTagType.STRING.getId(), strings.tagId());
        assertEquals(List.of(new StringTag("a"), new StringTag("b"), new StringTag("")),
            strings.entries());
    }

    @Test
    public void readsEmptyListsOfAnyElementType() throws IOException {
        CompoundTag level = level();
        assertEquals(new ListTag(NbtTagType.END.getId(), List.of()),
            entry(level, "emptyListOfEnd", ListTag.class));
        assertEquals(new ListTag(NbtTagType.BYTE.getId(), List.of()),
            entry(level, "emptyListOfByte", ListTag.class));
        assertEquals(new ListTag(NbtTagType.COMPOUND.getId(), List.of()),
            entry(level, "emptyListOfCompound", ListTag.class));
    }

    @Test
    public void readsNestedLists() throws IOException {
        ListTag lists = entry(level(), "listOfLists", ListTag.class);
        assertEquals(NbtTagType.LIST.getId(), lists.tagId());
        assertEquals(List.of(
            new ListTag(NbtTagType.INT.getId(), List.of(new IntTag(1), new IntTag(2))),
            new ListTag(NbtTagType.END.getId(), List.of()),
            new ListTag(NbtTagType.STRING.getId(), List.of(new StringTag("x")))), lists.entries());
    }

    @Test
    public void readsListsOfCompoundsAndArrays() throws IOException {
        CompoundTag level = level();
        ListTag compounds = entry(level, "listOfCompounds", ListTag.class);
        assertEquals(NbtTagType.COMPOUND.getId(), compounds.tagId());
        assertEquals(3, compounds.entries().size());
        for (int index = 0; index < 2; index++) {
            CompoundTag compound = assertInstanceOf(CompoundTag.class, compounds.entries().get(index));
            assertEquals(List.of("name", "created-on"), List.copyOf(compound.entries().keySet()));
            assertEquals("Compound tag #" + index, entry(compound, "name", StringTag.class).value());
            assertEquals(1264099775885L, entry(compound, "created-on", LongTag.class).value());
        }

        assertEquals(new CompoundTag(Map.of()), compounds.entries().get(2));

        ListTag arrays = entry(level, "listOfByteArrays", ListTag.class);
        assertEquals(NbtTagType.BYTE_ARRAY.getId(), arrays.tagId());
        assertArrayEquals(new byte[]{1, 2, 3},
            assertInstanceOf(ByteArrayTag.class, arrays.entries().get(0)).value());
        assertArrayEquals(new byte[0], assertInstanceOf(ByteArrayTag.class, arrays.entries().get(1)).value());
    }

    @Test
    public void readsNestedCompounds() throws IOException {
        CompoundTag level = level();
        assertEquals(new CompoundTag(Map.of()), level.entries().get("emptyCompound"));

        CompoundTag nested = entry(level, "nested compound test", CompoundTag.class);
        assertEquals(List.of("egg", "ham"), List.copyOf(nested.entries().keySet()));
        CompoundTag egg = entry(nested, "egg", CompoundTag.class);
        assertEquals("Eggbert", entry(egg, "name", StringTag.class).value());
        assertEquals(0.5f, entry(egg, "value", FloatTag.class).value());
        CompoundTag ham = entry(nested, "ham", CompoundTag.class);
        assertEquals("Hampus", entry(ham, "name", StringTag.class).value());
        assertEquals(0.75f, entry(ham, "value", FloatTag.class).value());
    }

    @Test
    public void readsDeeplyNestedCompounds() throws IOException {
        CompoundTag current = entry(level(), "deep", CompoundTag.class);
        for (int depth = 0; depth < 32; depth++) {
            current = entry(current, "next", CompoundTag.class);
        }

        assertEquals(Map.of("bottom", new StringTag("reached")), current.entries());
    }

    @Test
    public void acceptsNestingWellWithinTheDepthLimit() {
        CompoundTag current = parseLevel(out -> nestedCompounds(out, 500));
        for (int depth = 0; depth < 500; depth++) {
            current = entry(current, "next", CompoundTag.class);
        }

        assertTrue(current.entries().isEmpty());
    }

    @Test
    public void exposesChildrenWithIndexLabels() throws IOException {
        CompoundTag level = level();
        assertEquals(List.of("[0]", "[1]", "[2]", "[3]", "[4]"),
            List.copyOf(entry(level, "intArray", IntArrayTag.class).children().keySet()));
        assertEquals(new LongTag(Long.MIN_VALUE),
            entry(level, "longArray", LongArrayTag.class).children().get("[4]"));
        assertEquals(new ByteTag((byte) 62), entry(level, "byteArray", ByteArrayTag.class).children()
            .get("[1]"));
        assertEquals(new StringTag(""), entry(level, "listOfStrings", ListTag.class).children()
            .get("[2]"));
        assertEquals(LEVEL_KEYS, List.copyOf(level.children().keySet()));
        assertTrue(entry(level, "string", StringTag.class).children().isEmpty());
    }

    @Test
    public void rejectsEmptyInput() {
        assertThrows(NbtParseException.class, () -> NbtParser.parse(new byte[0]));
    }

    @Test
    public void rejectsTheTruncatedFixture() throws IOException {
        byte[] truncated = fixture("truncated.nbt");
        NbtParseException exception = assertThrows(NbtParseException.class, () -> NbtParser.parse(truncated));
        assertNotNull(exception.getMessage());
        assertNotNull(exception.getCause());
    }

    @Test
    public void rejectsEveryTruncationOfAValidFile() throws IOException {
        byte[] data = fixture("all_tags.uncompressed.nbt");
        for (int length = 0; length < data.length; length++) {
            byte[] prefix = Arrays.copyOf(data, length);
            assertThrows(NbtParseException.class, () -> NbtParser.parse(prefix), "prefix of " + length + " bytes");
        }
    }

    @Test
    public void rejectsARootThatIsNotACompound() {
        for (byte type : new byte[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 11, 12, 13}) {
            byte[] data = {type, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};

            assertThrows(NbtParseException.class, () -> NbtParser.parse(data), "root type " + type);
        }
    }

    @Test
    public void rejectsAnUnknownEntryType() {
        assertThrows(NbtParseException.class, () -> NbtParser.parse(nbt(out -> rootCompound(out, "", body -> {
            body.writeByte(13);
            body.writeUTF("unknown");
            body.writeInt(0);
        }))));
    }

    @Test
    public void rejectsAnUnknownListElementType() {
        assertThrows(NbtParseException.class, () -> NbtParser.parse(nbt(out -> rootCompound(out, "", body -> {
            body.writeByte(NbtTagType.LIST.getId());
            body.writeUTF("list");
            body.writeByte(13);
            body.writeInt(1);
            body.writeInt(0);
        }))));
    }

    @Test
    public void rejectsANonEmptyListOfEndTags() {
        assertThrows(NbtParseException.class, () -> NbtParser.parse(nbt(out -> rootCompound(out, "", body -> {
            body.writeByte(NbtTagType.LIST.getId());
            body.writeUTF("list");
            body.writeByte(NbtTagType.END.getId());
            body.writeInt(3);
        }))));
    }

    @Test
    public void rejectsDuplicateEntryNames() {
        assertThrows(NbtParseException.class, () -> NbtParser.parse(nbt(out -> rootCompound(out, "", body -> {
            namedFloat(body, "same", 1);
            namedFloat(body, "same", 2);
        }))));
    }

    @Test
    public void rejectsAMissingEndTag() {
        byte[] data = nbt(out -> {
            out.writeByte(NbtTagType.COMPOUND.getId());
            out.writeUTF("");
            namedFloat(out, "value", 1);
        });

        assertThrows(NbtParseException.class, () -> NbtParser.parse(data));
    }

    @Test
    public void rejectsInvalidModifiedUtf8() {
        byte[] data = {NbtTagType.COMPOUND.getId(), 0, 2, (byte) 0xC0, (byte) 0x41, NbtTagType.END.getId()};

        assertThrows(NbtParseException.class, () -> NbtParser.parse(data));
    }

    @Test
    public void rejectsTheNegativeLengthFixture() throws IOException {
        byte[] data = fixture("negative_length.nbt");
        assertThrows(NbtParseException.class, () -> NbtParser.parse(data));
    }

    @Test
    public void rejectsNegativeArrayLengths() {
        for (byte type : new byte[]{7, 11, 12}) {
            byte[] data = nbt(out -> rootCompound(out, "", body -> {
                body.writeByte(type);
                body.writeUTF("array");
                body.writeInt(-1);
            }));

            assertThrows(NbtParseException.class, () -> NbtParser.parse(data), "array type " + type);
        }
    }

    @Test
    public void rejectsANegativeListLength() {
        assertThrows(NbtParseException.class, () -> NbtParser.parse(nbt(out -> rootCompound(out, "", body -> {
            body.writeByte(NbtTagType.LIST.getId());
            body.writeUTF("list");
            body.writeByte(NbtTagType.BYTE.getId());
            body.writeInt(-1);
        }))));
    }

    @Test
    public void rejectsLengthsLongerThanTheRemainingData() {
        for (byte type : new byte[]{7, 9, 11, 12}) {
            byte[] data = nbt(out -> rootCompound(out, "", body -> {
                body.writeByte(type);
                body.writeUTF("huge");
                if (type == NbtTagType.LIST.getId()) {
                    body.writeByte(NbtTagType.LONG_ARRAY.getId());
                }

                body.writeInt(Integer.MAX_VALUE);
            }));

            try {
                NbtParser.parse(data);
                fail("accepted type " + type);
            } catch (NbtParseException expected) {
                assertNotNull(expected.getMessage());
            } catch (OutOfMemoryError error) {
                fail("allocated the declared length of type " + type + " instead of rejecting it", error);
            }
        }
    }

    @Test
    public void rejectsTheTooDeepFixture() throws IOException {
        byte[] data = fixture("too_deep.nbt");
        assertThrows(NbtParseException.class, () -> NbtParser.parse(data));
    }

    @Test
    public void rejectsNestingThatWouldOverflowTheStack() {
        byte[] data = nbt(out -> rootCompound(out, "", body -> {
            body.writeByte(NbtTagType.LIST.getId());
            body.writeUTF("lists");
            for (int depth = 0; depth < 100_000; depth++) {
                body.writeByte(NbtTagType.LIST.getId());
                body.writeInt(1);
            }

            body.writeByte(NbtTagType.END.getId());
            body.writeInt(0);
        }));

        assertThrows(NbtParseException.class, () -> NbtParser.parse(data));
    }

    @Test
    public void readsTagTypesRegisteredByPlugins() {
        byte customId = 100;
        if (NbtTagTypeRegistry.findByByteId(customId) == null) {
            NbtTagTypeRegistry.register("test:custom", customId, CustomTag.class,
                reader -> new CustomTag(reader.readShort()));
        }

        CompoundTag level = parseLevel(out -> {
            out.writeByte(customId);
            out.writeUTF("custom");
            out.writeShort(1234);
            out.writeByte(NbtTagType.LIST.getId());
            out.writeUTF("customs");
            out.writeByte(customId);
            out.writeInt(2);
            out.writeShort(1);
            out.writeShort(2);
        });

        assertEquals(new CustomTag((short) 1234), level.entries().get("custom"));
        assertEquals(new ListTag(customId, List.of(new CustomTag((short) 1), new CustomTag((short) 2))),
            level.entries().get("customs"));
    }

    @Test
    public void refusesToRegisterAnAlreadyUsedId() {
        assertThrows(IllegalArgumentException.class, () -> NbtTagTypeRegistry.register("test:byte_again",
            NbtTagType.BYTE.getId(), CustomTag.class, reader -> new CustomTag(reader.readShort())));
    }

    @Test
    public void findsTheDefaultDefinitions() {
        for (NbtTagType type : NbtTagType.values()) {
            NbtTagTypeDefinition<?> definition = NbtTagTypeRegistry.findByType(type);
            assertNotNull(definition, type.name());
            assertEquals(type.getId(), definition.id());
            assertSame(definition, NbtTagTypeRegistry.findByByteId(type.getId()));
            assertSame(definition, NbtTagTypeRegistry.findByClass(definition.clazz()));
        }
    }

    private static CompoundTag level() throws IOException {
        CompoundTag root = assertInstanceOf(CompoundTag.class, parseFixture("all_tags.uncompressed.nbt"));
        return entry(root, "Level", CompoundTag.class);
    }

    private static CompoundTag parseLevel(NbtWriter body) {
        CompoundTag root = assertInstanceOf(CompoundTag.class,
            NbtParser.parse(nbt(out -> rootCompound(out, "Level", body))));
        return entry(root, "Level", CompoundTag.class);
    }

    private static <T extends NbtTag> T entry(CompoundTag compound, String name, Class<T> type) {
        return assertInstanceOf(type, compound.entries().get(name), name);
    }

    private static NbtTag parseFixture(String name) throws IOException {
        return NbtParser.parse(fixture(name));
    }

    private static byte[] fixture(String name) throws IOException {
        try (InputStream input = NbtParserTest.class.getResourceAsStream("/nbt/" + name)) {
            assertNotNull(input, name);
            return input.readAllBytes();
        }
    }

    private static void rootCompound(DataOutputStream out, String name, NbtWriter body) throws IOException {
        out.writeByte(NbtTagType.COMPOUND.getId());
        out.writeUTF(name);
        body.write(out);
        out.writeByte(NbtTagType.END.getId());
    }

    private static void namedFloat(DataOutputStream out, String name, float value) throws IOException {
        out.writeByte(NbtTagType.FLOAT.getId());
        out.writeUTF(name);
        out.writeFloat(value);
    }

    private static void nestedCompounds(DataOutputStream out, int depth) throws IOException {
        for (int level = 0; level < depth; level++) {
            out.writeByte(NbtTagType.COMPOUND.getId());
            out.writeUTF("next");
        }

        for (int level = 0; level < depth; level++) {
            out.writeByte(NbtTagType.END.getId());
        }
    }

    private static byte[] nbt(NbtWriter writer) {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            writer.write(out);
        } catch (IOException exception) {
            throw new AssertionError(exception);
        }

        return bytes.toByteArray();
    }

    @FunctionalInterface
    private interface NbtWriter {
        void write(DataOutputStream out) throws IOException;
    }

    private record CustomTag(short value) implements NbtTag {
        @Override
        public void writeSnbt(StringBuilder builder, int indentLevel, SnbtFormat format) {
            builder.append(value).append('s');
        }

        @Override
        public void write(dev.railroadide.railroad.minecraft.nbt.io.NbtWriter writer) {
            writer.writeShort(value);
        }
    }
}
