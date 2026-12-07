package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtFormat;
import dev.railroadide.railroad.minecraft.nbt.snbt.SnbtParser;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.IntTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class NbtDocumentTest {
    private static final String ORIGINAL = "{a:{x:1,y:[1,2]},b:{z:3}}";
    private final List<String> changes = new ArrayList<>();
    private final NbtDocument document = new NbtDocument(SnbtParser.parse(ORIGINAL), root -> changes.add(snbt(root)));

    @Test
    public void changesNestedTagsAndSharesTheRest() {
        NbtTag untouched = document.get(path(1));
        document.replace(path(0, 1, 0), new IntTag(9));
        document.insert(path(0), 0, "w", new IntTag(0));
        document.rename(path(0, 1), "renamed");
        document.remove(path(0, 2, 1));
        assertEquals("{a:{w:0,renamed:1,y:[9]},b:{z:3}}", snbt(document.root()));
        assertEquals(4, changes.size());
        assertEquals(snbt(document.root()), changes.getLast());
        assertSame(untouched, document.get(path(1)));
    }

    @Test
    public void undoesAndRedoesChanges() {
        assertFalse(document.canUndo());
        document.undo();
        NbtTag original = document.root();
        document.remove(path(1));
        document.rename(path(0), "c");
        document.undo();
        assertEquals("{a:{x:1,y:[1,2]}}", snbt(document.root()));
        document.undo();
        assertSame(original, document.root());
        assertFalse(document.canUndo());

        document.redo();
        document.redo();
        assertEquals("{c:{x:1,y:[1,2]}}", snbt(document.root()));
        assertFalse(document.canRedo());

        document.undo();
        document.remove(path(0));
        assertFalse(document.canRedo());
        assertEquals("{}", changes.getLast());
    }

    @Test
    public void staysUnchangedWhenAChangeIsRefused() {
        boolean[] refusing = new boolean[1];
        var refused = new NbtDocument(SnbtParser.parse(ORIGINAL), _ -> {
            if (refusing[0])
                throw new NbtEditException("refused");
        });

        assertThrows(NbtEditException.class, () -> refused.rename(path(0), "b"));
        assertFalse(refused.canUndo());

        refused.remove(path(1));
        refusing[0] = true;
        String before = snbt(refused.root());
        assertThrows(NbtEditException.class, () -> refused.remove(path(0)));
        assertThrows(NbtEditException.class, refused::undo);
        assertEquals(before, snbt(refused.root()));
        assertTrue(refused.canUndo());
        assertFalse(refused.canRedo());
    }

    @Test
    public void refusesNamesAndValuesTooLongToEncode() {
        String tooLong = "a".repeat(65536);
        assertThrows(NbtEditException.class, () -> document.rename(path(0), tooLong));
        assertThrows(NbtEditException.class, () -> document.insert(path(0), 0, tooLong, new IntTag(1)));
        assertThrows(NbtEditException.class, () -> document.insert(path(0), 0, "s", new StringTag(tooLong)));
        assertThrows(NbtEditException.class, () -> document.replace(path(0, 0), new StringTag(tooLong)));
        assertEquals(ORIGINAL, snbt(document.root()));
        assertFalse(document.canUndo());
        assertEquals(List.of(), changes);
    }

    private static NbtPath path(Integer... indexes) {
        return new NbtPath(List.of(indexes));
    }

    private static String snbt(NbtTag tag) {
        var builder = new StringBuilder();
        tag.writeSnbt(builder, 0, new SnbtFormat(false));
        return builder.toString();
    }
}
