package dev.railroadide.railroad.minecraft.region;

import dev.railroadide.railroad.minecraft.nbt.NbtSerializer;
import dev.railroadide.railroad.minecraft.nbt.io.NbtCompression;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.CompoundTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.IntTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.StringTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

public class WorldVersionTest {
    @TempDir
    public Path world;
    private Path regionFile;

    @BeforeEach
    public void createRegionFolder() throws IOException {
        Path folder = Files.createDirectories(world.resolve("dimensions/minecraft/overworld/region"));
        regionFile = folder.resolve("r.0.0.mca");
    }

    @Test
    public void readsTheVersionFromTheLevelFileAboveTheRegion() throws IOException {
        writeLevel(world, Map.of("Version", new CompoundTag(Map.of("Name", new StringTag("26.1.1")))));
        assertEquals(Optional.of("26.1.1"), WorldVersion.find(regionFile));
    }

    @Test
    public void usesTheClosestLevelFile() throws IOException {
        writeLevel(world, Map.of("Version", new CompoundTag(Map.of("Name", new StringTag("outer")))));
        writeLevel(world.resolve("dimensions"),
            Map.of("Version", new CompoundTag(Map.of("Name", new StringTag("inner")))));
        assertEquals(Optional.of("inner"), WorldVersion.find(regionFile));
    }

    @Test
    public void findsNothingWhenTheLevelFileHasNoVersionName() throws IOException {
        writeLevel(world, Map.of());
        assertEquals(Optional.empty(), WorldVersion.find(regionFile));

        writeLevel(world, Map.of("Version", new CompoundTag(Map.of())));
        assertEquals(Optional.empty(), WorldVersion.find(regionFile));

        writeLevel(world, Map.of("Version", new CompoundTag(Map.of("Name", new IntTag(1)))));
        assertEquals(Optional.empty(), WorldVersion.find(regionFile));
    }

    @Test
    public void rejectsADamagedLevelFile() throws IOException {
        Files.write(world.resolve("level.dat"), new byte[]{1, 2, 3});

        assertThrows(NbtParseException.class, () -> WorldVersion.find(regionFile));
    }

    private static void writeLevel(Path folder, Map<String, NbtTag> data) throws IOException {
        var level = new CompoundTag(Map.of("", new CompoundTag(Map.of("Data", new CompoundTag(data)))));
        Files.write(folder.resolve("level.dat"), NbtCompression.GZIP.compress(NbtSerializer.serialize(level)));
    }
}
