package dev.railroadide.railroad.minecraft.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads the files of Minecraft and of the mods in a project as if they were in one place.
 */
public final class GameAssets implements AutoCloseable {
    private final ZipFile jar;
    private final List<Path> folders;

    /**
     * Opens a client jar, which stays open until {@link #close()} is called.
     *
     * @param jar client jar to read
     * @param folders resource folders of mods, which are searched before the jar because mods can replace its files
     * @throws IOException if the jar cannot be opened
     */
    public GameAssets(Path jar, List<Path> folders) throws IOException {
        this.jar = new ZipFile(jar.toFile());
        this.folders = List.copyOf(folders);
    }

    /**
     * Opens a file.
     *
     * @param path path of the file, such as {@code assets/minecraft/textures/block/stone.png}
     * @return content of the file, which the caller must close, or null if it does not exist
     * @throws IOException if the file cannot be read
     */
    public @Nullable InputStream open(String path) throws IOException {
        for (Path folder : folders) {
            Path file = folder.resolve(path);
            if (Files.isRegularFile(file))
                return Files.newInputStream(file);
        }

        ZipEntry entry = jar.getEntry(path);
        return entry == null ? null : jar.getInputStream(entry);
    }

    /**
     * Reads a JSON file.
     *
     * @param path path of the file, such as {@code assets/minecraft/blockstates/stone.json}
     * @return content of the file, or null if it does not exist
     * @throws IOException if the file cannot be read
     */
    public @Nullable JsonObject readJson(String path) throws IOException {
        try (InputStream input = open(path)) {
            if (input == null)
                return null;

            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Override
    public void close() throws IOException {
        jar.close();
    }
}
