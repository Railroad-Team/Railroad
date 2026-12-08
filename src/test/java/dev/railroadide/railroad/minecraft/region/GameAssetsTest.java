package dev.railroadide.railroad.minecraft.region;

import com.google.gson.JsonParseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

public class GameAssetsTest {
    @TempDir
    public Path tempDirectory;
    private Path jar;
    private Path first;
    private Path second;

    @BeforeEach
    public void createFiles() throws IOException {
        jar = tempDirectory.resolve("client.jar");
        try (var output = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (String name : List.of("jar", "shared", "replaced")) {
                output.putNextEntry(new ZipEntry("assets/" + name + ".json"));
                output.write("{\"from\": \"jar\"}".getBytes(StandardCharsets.UTF_8));
            }
        }

        first = Files.createDirectories(tempDirectory.resolve("first/assets")).getParent();
        second = Files.createDirectories(tempDirectory.resolve("second/assets")).getParent();
        Files.writeString(first.resolve("assets/shared.json"), "{\"from\": \"first\"}");
        Files.writeString(second.resolve("assets/shared.json"), "{\"from\": \"second\"}");
        Files.writeString(second.resolve("assets/replaced.json"), "{\"from\": \"second\"}");
        Files.writeString(second.resolve("assets/damaged.json"), "[");
    }

    @Test
    public void searchesTheFoldersInOrderBeforeTheJar() throws IOException {
        try (var assets = new GameAssets(jar, List.of(first, second))) {
            assertEquals("first", assets.readJson("assets/shared.json").get("from").getAsString());
            assertEquals("second", assets.readJson("assets/replaced.json").get("from").getAsString());
            assertEquals("jar", assets.readJson("assets/jar.json").get("from").getAsString());
            try (InputStream input = assets.open("assets/jar.json")) {
                assertEquals("{\"from\": \"jar\"}", new String(input.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    @Test
    public void findsNothingWhenNoPlaceHasTheFile() throws IOException {
        try (var assets = new GameAssets(jar, List.of(first))) {
            assertNull(assets.open("assets/missing.json"));
            assertNull(assets.readJson("assets/missing.json"));
            assertNull(assets.open("assets"));
        }
    }

    @Test
    public void rejectsDamagedJson() throws IOException {
        try (var assets = new GameAssets(jar, List.of(second))) {
            assertThrows(JsonParseException.class, () -> assets.readJson("assets/damaged.json"));
        }
    }
}
