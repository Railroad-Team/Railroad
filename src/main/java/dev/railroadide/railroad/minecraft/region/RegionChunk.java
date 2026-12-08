package dev.railroadide.railroad.minecraft.region;

/**
 * A chunk as stored in a {@link RegionFile}, with its data still compressed.
 * <p>
 * The position is relative to the region. The position in the world also depends on the region's own position, which is
 * only found in the name of the file: the chunk at (3, 7) in {@code r.1.0.mca} is chunk
 * (1 * 32 + 3, 0 * 32 + 7) = (35, 7) of the world.
 * <p>
 * The compression type is one of:
 * <ul>
 * <li>1: gzip</li>
 * <li>2: zlib, which Minecraft uses by default</li>
 * <li>3: uncompressed</li>
 * <li>4: LZ4</li>
 * <li>127: a custom algorithm of a third-party server</li>
 * </ul>
 * Adding 128 to the type means that the chunk was too large for the region file. Its data is then empty here and stored
 * in a separate {@code .mcc} file instead.
 *
 * @param localX X position within the region, from 0 to 31
 * @param localZ Z position within the region, from 0 to 31
 * @param timestamp time of the last save in seconds since the Unix epoch
 * @param compression compression type of the data
 * @param data compressed NBT, without the length and compression type stored before it
 */
public record RegionChunk(int localX, int localZ, int timestamp, int compression, byte[] data) {
}
