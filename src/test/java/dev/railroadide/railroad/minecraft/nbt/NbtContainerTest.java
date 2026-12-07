package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtContainer;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagType;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

public class NbtContainerTest {
    @Test
    public void editsCompoundsWithoutReorderingThem() {
        NbtContainer compound = parse("{a:1,b:2,c:3}");
        assertEquals("{a:1,b:9b,c:3}", snbt(compound.set(1, new ByteTag((byte) 9))));
        assertEquals("{a:1,x:9b,b:2,c:3}", snbt(compound.insert(1, "x", new ByteTag((byte) 9))));
        assertEquals("{a:1,b:2,c:3,x:9b}", snbt(compound.insert(3, "x", new ByteTag((byte) 9))));
        assertEquals("{a:1,c:3}", snbt(compound.remove(1)));
        assertEquals("{a:1,x:2,c:3}", snbt(compound.rename(1, "x")));
        assertEquals("{a:1,b:2,c:3}", snbt(compound.rename(1, "b")));
        assertEquals("{a:1,b:2,c:3}", snbt(compound));
    }

    @Test
    public void refusesNamesThatAreAlreadyUsed() {
        NbtContainer compound = parse("{a:1,b:2}");
        assertThrows(NbtEditException.class, () -> compound.insert(0, "b", new IntTag(1)));
        assertThrows(NbtEditException.class, () -> compound.rename(0, "b"));
    }

    @Test
    public void editsListsOfOneType() {
        NbtContainer list = parse("[1,2,3]");
        assertEquals("[1,9,3]", snbt(list.set(1, new IntTag(9))));
        assertEquals("[9,1,2,3]", snbt(list.insert(0, null, new IntTag(9))));
        assertEquals("[1,2]", snbt(list.remove(2)));
        assertThrows(NbtEditException.class, () -> list.insert(0, null, new StringTag("a")));
        assertThrows(NbtEditException.class, () -> list.set(0, new StringTag("a")));
        assertThrows(UnsupportedOperationException.class, () -> list.rename(0, "a"));
        assertEquals(List.of(NbtTagType.INT.getId()), accepted(list));
    }

    @Test
    public void givesAnEmptyListTheTypeOfItsFirstElement() {
        var list = new ListTag(NbtTagType.BYTE.getId(), List.of());
        assertEquals(new ListTag(NbtTagType.STRING.getId(), List.of(new StringTag("a"))),
            list.insert(0, null, new StringTag("a")));
        assertEquals(NbtTagType.values().length - 1, accepted(list).size());
        assertThrows(NbtEditException.class, () -> list.insert(0, null, new EndTag()));
    }

    @Test
    public void editsArrays() {
        for (String type : List.of("B", "I", "L")) {
            String suffix = type.equals("I") ? "" : type.toLowerCase();
            NbtContainer array = parse("[" + type + ";1" + suffix + ",2" + suffix + ",3" + suffix + "]");
            NbtTag last = array.get(2);
            assertEquals(List.of(1, 3, 3), elements(array.set(1, last)));
            assertEquals(List.of(3, 1, 2, 3), elements(array.insert(0, null, last)));
            assertEquals(List.of(1, 2, 3, 3), elements(array.insert(3, null, last)));
            assertEquals(List.of(2, 3), elements(array.remove(0)));
            assertEquals(List.of(1, 2), elements(array.remove(2)));
            assertEquals(List.of(1, 2, 3), elements(array));
            assertEquals(1, accepted(array).size());
            assertThrows(NbtEditException.class, () -> array.insert(0, null, new ShortTag((short) 1)));
            assertThrows(IndexOutOfBoundsException.class, () -> array.remove(3));
        }
    }

    private static NbtContainer parse(String snbt) {
        return assertInstanceOf(NbtContainer.class, SnbtParser.parse(snbt));
    }

    private static String snbt(NbtTag tag) {
        var builder = new StringBuilder();
        tag.writeSnbt(builder, 0, new SnbtFormat(false));
        return builder.toString();
    }

    private static List<Integer> elements(NbtContainer array) {
        assertEquals(array.size(), array.children().size());
        return array.children().values().stream()
            .map(tag -> Integer.parseInt(snbt(tag).replaceAll("[^0-9]", "")))
            .collect(Collectors.toList());
    }

    private static List<Byte> accepted(NbtContainer container) {
        return NbtTagTypeRegistry.values().stream().filter(container::accepts).map(NbtTagTypeDefinition::id)
            .filter(id -> id <= NbtTagType.LONG_ARRAY.getId()).toList();
    }
}
