package dev.railroadide.railroad.minecraft.nbt.io;

import dev.railroadide.railroad.utility.FileUtils;

import java.io.*;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Compression applied to a whole binary NBT file.
 */
public enum NbtCompression {
    /**
     * Uncompressed data.
     */
    NONE,
    /**
     * Data in the gzip format.
     */
    GZIP,
    /**
     * Data in the zlib format.
     */
    ZLIB;

    /**
     * Detects the compression of a file from its header.
     *
     * @param data file content
     * @return the detected compression, or {@link #NONE} if the header is neither gzip nor zlib
     */
    public static NbtCompression detect(byte[] data) {
        if (FileUtils.isGzipData(data))
            return GZIP;

        return FileUtils.isZlibData(data) ? ZLIB : NONE;
    }

    /**
     * Decompresses data stored with this compression.
     *
     * @param data compressed content
     * @return decompressed content, which is the given array for {@link #NONE}
     * @throws IOException if the content is corrupt or ends early
     */
    public byte[] decompress(byte[] data) throws IOException {
        if (this == NONE)
            return data;

        var bytes = new ByteArrayInputStream(data);
        try (InputStream input = this == GZIP ? new GZIPInputStream(bytes) : new InflaterInputStream(bytes)) {
            return input.readAllBytes();
        }
    }

    /**
     * Compresses data with this compression.
     *
     * @param data uncompressed content
     * @return compressed content, which is the given array for {@link #NONE}
     * @throws IOException if the content cannot be compressed
     */
    public byte[] compress(byte[] data) throws IOException {
        if (this == NONE)
            return data;

        var bytes = new ByteArrayOutputStream();
        try (OutputStream output = this == GZIP ? new GZIPOutputStream(bytes) : new DeflaterOutputStream(bytes)) {
            output.write(data);
        }

        return bytes.toByteArray();
    }
}
