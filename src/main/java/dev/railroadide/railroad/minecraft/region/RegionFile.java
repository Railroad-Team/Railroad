package dev.railroadide.railroad.minecraft.region;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The contents of an Anvil region file ({@code .mca}), which stores an area of 32 by 32 chunks.
 * <p>
 * A region file works like a book. It is divided into pages of 4096 bytes, called sectors, and starts with a contents
 * page that says which sector each chunk is on:
 *
 * <pre>
 * byte 0     location table   1024 ints, one per chunk: where the chunk is stored
 * byte 4096  timestamp table  1024 ints, one per chunk: when the chunk was last saved
 * byte 8192  chunks           in any order, each starting at the beginning of a sector
 * </pre>
 *
 * Both tables list the chunks in the same order: (0, 0), (1, 0), ... (31, 0), (0, 1), and so on. A chunk is stored as:
 *
 * <pre>
 * 4 bytes           length       size of the compression type and data together
 * 1 byte            compression  how the data is compressed, see {@link RegionChunk#compression()}
 * length - 1 bytes  data         compressed NBT
 * </pre>
 *
 * All numbers are big-endian.
 *
 * @param chunks stored chunks, ordered by Z and then X position
 */
public record RegionFile(List<RegionChunk> chunks) {
    /**
     * Number of chunks along each side of a region.
     */
    private static final int REGION_WIDTH = 32;

    /**
     * Number of entries in each table, one for every chunk the region can hold.
     */
    private static final int CHUNK_COUNT = REGION_WIDTH * REGION_WIDTH;

    /**
     * Size of a sector in bytes. Each table fills exactly one: 1024 entries of 4 bytes.
     */
    private static final int SECTOR_SIZE = 4096;

    /**
     * Size of the location and timestamp tables together. Chunks can only be stored after them.
     */
    private static final int HEADER_SIZE = SECTOR_SIZE * 2;

    /**
     * Size of the length (4 bytes) and compression type (1 byte) stored before a chunk's data.
     */
    private static final int CHUNK_HEADER_SIZE = Integer.BYTES + Byte.BYTES;

    /**
     * Copies the chunks.
     *
     * @param chunks stored chunks, ordered by Z and then X position
     */
    public RegionFile {
        chunks = List.copyOf(chunks);
    }

    /**
     * Reads the chunks of a region file without decompressing them. Chunks that lie outside the file are skipped.
     *
     * @param data complete file content, which may be empty
     * @return region with the readable chunks
     * @throws NbtParseException if the file ends within its header
     */
    public static RegionFile parse(byte[] data) throws NbtParseException {
        // Minecraft leaves empty region files behind for areas where it has saved nothing yet.
        if (data.length == 0)
            return new RegionFile(List.of());

        if (data.length < HEADER_SIZE)
            throw new NbtParseException("Region header is incomplete: " + data.length + " of " + HEADER_SIZE
                + " bytes");

        // A ByteBuffer is big-endian by default and can read from any position, so we can jump around the file.
        ByteBuffer buffer = ByteBuffer.wrap(data);
        List<RegionChunk> chunks = new ArrayList<>();
        for (int index = 0; index < CHUNK_COUNT; index++) {
            // Step 1: look the chunk up in the location table. Its entry packs two numbers into one int:
            //
            // 00 00 02 | 03
            // sector 2 | 3 sectors long
            //
            // Shifting right by 8 bits drops the sector count and leaves the sector the chunk starts at. The count is
            // not needed, because the chunk stores its exact length.
            int location = buffer.getInt(index * Integer.BYTES);

            // Step 2: turn the sector into a byte position. This is a long because a corrupt entry can point further
            // than an int can count.
            long position = (long) (location >>> 8) * SECTOR_SIZE;

            // A chunk that was never generated has the location 0, which is inside the header, so it is skipped here
            // together with corrupt entries that point into the header or past the end of the file.
            if (position < HEADER_SIZE || position + CHUNK_HEADER_SIZE > data.length)
                continue;

            // Step 3: jump to the chunk and find out where it ends. The length counts the compression type and the
            // data, but not the 4 bytes of the length itself, so those are added on top.
            int start = (int) position;
            int length = buffer.getInt(start);
            long end = position + Integer.BYTES + length;

            // The end is compared with the file size rather than with a whole number of sectors, because the last
            // sector of a file is not always filled up.
            if (length < 1 || end > data.length)
                continue;

            // Step 4: read the compression type. Java bytes are signed, so types from 128 up would become negative
            // without the conversion.
            int compression = Byte.toUnsignedInt(buffer.get(start + Integer.BYTES));

            // Step 5: copy the data, which follows the length and compression type. It stays compressed until needed.
            byte[] chunkData = Arrays.copyOfRange(data, start + CHUNK_HEADER_SIZE, (int) end);

            // Step 6: look up the timestamp, which has the same index in the second table.
            int timestamp = buffer.getInt(SECTOR_SIZE + index * Integer.BYTES);

            // The tables go through X first and then Z, so every 32 entries start a new row.
            int localX = index % REGION_WIDTH;
            int localZ = index / REGION_WIDTH;
            chunks.add(new RegionChunk(localX, localZ, timestamp, compression, chunkData));
        }

        return new RegionFile(chunks);
    }
}
