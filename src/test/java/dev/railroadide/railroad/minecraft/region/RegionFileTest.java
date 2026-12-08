package dev.railroadide.railroad.minecraft.region;

import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.NbtSerializer;
import dev.railroadide.railroad.minecraft.nbt.io.NbtCompression;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.IntTag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class RegionFileTest {
    private static final int SECTOR_SIZE = 4096;
    private static final byte[] DATA = {10, 20, 30};

    @Test
    public void readsAnEmptyFileAsARegionWithoutChunks() {
        assertEquals(List.of(), RegionFile.parse(new byte[0]).chunks());
    }

    @Test
    public void readsAHeaderWithoutChunks() {
        assertEquals(List.of(), RegionFile.parse(new byte[SECTOR_SIZE * 2]).chunks());
    }

    @Test
    public void rejectsAnIncompleteHeader() {
        assertThrows(NbtParseException.class, () -> RegionFile.parse(new byte[1]));
        assertThrows(NbtParseException.class, () -> RegionFile.parse(new byte[SECTOR_SIZE * 2 - 1]));
    }

    @Test
    public void readsAChunk() {
        ByteBuffer file = region(3);
        putLocation(file, 3, 7, 2);
        file.putInt(SECTOR_SIZE + (3 + 7 * 32) * 4, 1_700_000_000);
        putChunk(file, 2, DATA.length + 1, 2, DATA);

        RegionChunk chunk = onlyChunk(file.array());
        assertEquals(3, chunk.localX());
        assertEquals(7, chunk.localZ());
        assertEquals(1_700_000_000, chunk.timestamp());
        assertEquals(2, chunk.compression());
        assertArrayEquals(DATA, chunk.data());
    }

    @Test
    public void readsChunksStoredOutOfOrder() {
        ByteBuffer file = region(4);
        putLocation(file, 0, 0, 3);
        putLocation(file, 31, 31, 2);
        putChunk(file, 3, 2, 2, new byte[]{1});

        putChunk(file, 2, 2, 2, new byte[]{2});

        List<RegionChunk> chunks = RegionFile.parse(file.array()).chunks();
        assertEquals(2, chunks.size());
        assertEquals(0, chunks.getFirst().localX());
        assertEquals(0, chunks.getFirst().localZ());
        assertArrayEquals(new byte[]{1}, chunks.getFirst().data());
        assertEquals(31, chunks.getLast().localX());
        assertEquals(31, chunks.getLast().localZ());
        assertArrayEquals(new byte[]{2}, chunks.getLast().data());
    }

    @Test
    public void readsALastChunkWithoutPadding() {
        ByteBuffer file = ByteBuffer.allocate(SECTOR_SIZE * 2 + 5 + DATA.length);
        putLocation(file, 0, 0, 2);
        putChunk(file, 2, DATA.length + 1, 2, DATA);

        assertArrayEquals(DATA, onlyChunk(file.array()).data());
    }

    @Test
    public void readsTheCompressionTypeOfAnExternalChunkAsUnsigned() {
        ByteBuffer file = region(3);
        putLocation(file, 0, 0, 2);
        putChunk(file, 2, 1, 130, new byte[0]);

        RegionChunk chunk = onlyChunk(file.array());
        assertEquals(130, chunk.compression());
        assertEquals(0, chunk.data().length);
    }

    @Test
    public void skipsChunksOutsideTheFileAndKeepsTheOthers() {
        for (int sector : new int[]{1, 4, 0x7FFFFF, 0xFFFFFF}) {
            ByteBuffer file = region(3);
            putLocation(file, 0, 0, sector);
            putLocation(file, 1, 0, 2);
            putChunk(file, 2, DATA.length + 1, 2, DATA);

            assertEquals(1, onlyChunk(file.array()).localX(), "sector " + sector);
        }
    }

    @Test
    public void skipsChunksWithAnInvalidLengthAndKeepsTheOthers() {
        for (int length : new int[]{Integer.MIN_VALUE, -1, 0, SECTOR_SIZE - 3, Integer.MAX_VALUE}) {
            ByteBuffer file = region(4);
            putLocation(file, 0, 0, 3);
            putLocation(file, 1, 0, 2);
            putChunk(file, 3, length, 2, DATA);
            putChunk(file, 2, DATA.length + 1, 2, DATA);

            assertEquals(1, onlyChunk(file.array()).localX(), "length " + length);
        }
    }

    @Test
    public void chunkDataCanBeParsedAsNbt() throws IOException {
        NbtTag document = new CompoundTag(Map.of("", new CompoundTag(Map.of("xPos", new IntTag(35)))));
        byte[] data = NbtCompression.ZLIB.compress(NbtSerializer.serialize(document));
        ByteBuffer file = region(3);
        putLocation(file, 3, 0, 2);
        putChunk(file, 2, data.length + 1, 2, data);

        assertEquals(document, NbtParser.parse(onlyChunk(file.array()).data()));
    }

    private static RegionChunk onlyChunk(byte[] file) {
        List<RegionChunk> chunks = RegionFile.parse(file).chunks();
        assertEquals(1, chunks.size());
        return chunks.getFirst();
    }

    private static ByteBuffer region(int sectors) {
        return ByteBuffer.allocate(sectors * SECTOR_SIZE);
    }

    private static void putLocation(ByteBuffer file, int localX, int localZ, int sector) {
        file.putInt((localX + localZ * 32) * 4, sector << 8 | 1);
    }

    private static void putChunk(ByteBuffer file, int sector, int length, int compression, byte[] data) {
        int position = sector * SECTOR_SIZE;
        file.putInt(position, length);
        file.put(position + 4, (byte) compression);
        file.put(position + 5, data);
    }
}
