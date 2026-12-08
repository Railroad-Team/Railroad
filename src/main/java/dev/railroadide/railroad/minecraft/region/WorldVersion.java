package dev.railroadide.railroad.minecraft.region;

import dev.railroadide.railroad.minecraft.nbt.NbtParser;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Finds the Minecraft version a world was last saved with.
 */
public final class WorldVersion {
    private WorldVersion() {
    }

    /**
     * Reads the version from the {@code level.dat} in the closest folder above a region file.
     *
     * @param regionFile region file inside the world
     * @return version name, such as {@code 1.21.5}, or empty if there is no {@code level.dat} or it has no version
     * @throws IOException if {@code level.dat} cannot be read
     * @throws NbtParseException if {@code level.dat} is not valid NBT
     */
    public static Optional<String> find(Path regionFile) throws IOException {
        for (Path folder = regionFile.toAbsolutePath().getParent(); folder != null; folder = folder.getParent()) {
            Path level = folder.resolve("level.dat");
            if (Files.isRegularFile(level))
                return read(level);
        }

        return Optional.empty();
    }

    private static Optional<String> read(Path level) throws IOException {
        NbtTag tag = NbtParser.parse(Files.readAllBytes(level));
        for (String name : List.of("", "Data", "Version", "Name")) {
            tag = tag.children().get(name);
            if (tag == null)
                return Optional.empty();
        }

        return tag instanceof StringTag(String value) ? Optional.of(value) : Optional.empty();
    }
}
