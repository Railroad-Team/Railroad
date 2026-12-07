package dev.railroadide.railroad.minecraft.nbt.io;

import dev.railroadide.railroad.utility.FileUtils;

import java.io.*;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.InflaterInputStream;

public enum NbtCompression {
    NONE,
    GZIP,
    ZLIB;

    public static NbtCompression detect(byte[] data) {
        if (FileUtils.isGzipData(data))
            return GZIP;

        return FileUtils.isZlibData(data) ? ZLIB : NONE;
    }

    public byte[] decompress(byte[] data) throws IOException {
        if (this == NONE)
            return data;

        var bytes = new ByteArrayInputStream(data);
        try (InputStream input = this == GZIP ? new GZIPInputStream(bytes) : new InflaterInputStream(bytes)) {
            return input.readAllBytes();
        }
    }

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
