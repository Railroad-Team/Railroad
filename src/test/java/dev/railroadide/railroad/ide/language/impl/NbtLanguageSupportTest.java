package dev.railroadide.railroad.ide.language.impl;

import dev.railroadide.railroad.ide.sst.provider.api.LanguageMatchInput;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageMatcher;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class NbtLanguageSupportTest {
    private static final byte[] UNCOMPRESSED = {0x0A, 0x00, 0x00, 0x00};

    @Test
    public void matchesUncompressedNbtWhateverTheFileIsCalled() {
        for (String name : List.of("level.dat", "data.bin", "no-extension")) {
            assertTrue(matches(name, UNCOMPRESSED), name);
        }
    }

    @Test
    public void matchesCompressedNbtOnlyForNbtExtensions() throws IOException {
        byte[] gzip = gzip(UNCOMPRESSED);
        byte[] zlib = zlib(UNCOMPRESSED, Deflater.DEFAULT_COMPRESSION);
        for (String name : List.of("level.dat", "LEVEL.DAT", "level.dat_old", "structure.nbt", "house.schem",
            "house.schematic", "build.litematic")) {
            assertTrue(matches(name, gzip), name);
            assertTrue(matches(name, zlib), name);
        }

        for (String name : List.of("backup.tar.gz", "archive.gz", "data.bin", "no-extension", "dat")) {
            assertFalse(matches(name, gzip), name);
            assertFalse(matches(name, zlib), name);
        }
    }

    @Test
    public void matchesZlibAtEveryCompressionLevel() throws IOException {
        for (int level = Deflater.NO_COMPRESSION; level <= Deflater.BEST_COMPRESSION; level++) {
            assertTrue(matches("level.dat", zlib(UNCOMPRESSED, level)), "level " + level);
        }
    }

    @Test
    public void rejectsOtherContent() {
        assertFalse(matches("level.dat", new byte[0]));
        assertFalse(matches("level.dat", new byte[]{0x0A}));

        assertFalse(matches("level.dat", "{\"json\": true}".getBytes()));
        assertFalse(matches("level.dat", new byte[]{0x78, (byte) 0xBB}), "zlib with a preset dictionary");
    }

    @Test
    public void matchesFromThePrefixWithoutReadingTheFile() throws IOException {
        Path missing = Path.of("does", "not", "exist", "level.dat");
        assertEquals(100, assertDoesNotThrow(() -> matcher().match(new LanguageMatchInput(missing,
            gzip(UNCOMPRESSED)))));
        assertEquals(0, assertDoesNotThrow(() -> matcher().match(new LanguageMatchInput(missing, new byte[0]))));
    }

    @Test
    public void canBeCreatedMoreThanOnce() {
        assertDoesNotThrow(() -> {
            new NbtLanguageSupport();
            new NbtLanguageSupport();
        });
    }

    private static boolean matches(String fileName, byte[] prefix) {
        return matcher().match(new LanguageMatchInput(Path.of(fileName), prefix)) > 0;
    }

    private static LanguageMatcher matcher() {
        return NbtLanguageSupport.INSTANCE.matcher();
    }

    private static byte[] gzip(byte[] data) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (OutputStream out = new GZIPOutputStream(bytes)) {
            out.write(data);
        }

        return bytes.toByteArray();
    }

    private static byte[] zlib(byte[] data, int level) throws IOException {
        var bytes = new ByteArrayOutputStream();
        var deflater = new Deflater(level);
        try (OutputStream out = new DeflaterOutputStream(bytes, deflater)) {
            out.write(data);
        } finally {
            deflater.end();
        }

        return bytes.toByteArray();
    }
}
