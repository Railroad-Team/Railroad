package dev.railroadide.railroad.minecraft.region;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ClientJarTest {
    @TempDir
    public Path tempDirectory;
    private Path railroad;
    private Path caches;

    @BeforeEach
    public void setDirectories() {
        railroad = tempDirectory.resolve("railroad");
        caches = tempDirectory.resolve("caches");
    }

    @Test
    public void findsTheJarOfEachDownloader() throws IOException {
        List<String> locations = List.of(
            "railroad/minecraft/1.21.5/client.jar",
            "caches/fabric-loom/1.21.5/minecraft-client.jar",
            "caches/neoformruntime/artifacts/minecraft_1.21.5_client.jar",
            "caches/minecraftforge/forgegradle/mavenizer/caches/minecraft_tasks/1.21.5/client.jar",
            "caches/forge_gradle/minecraft_repo/versions/1.21.5/client.jar");
        for (String location : locations) {
            Path jar = create(tempDirectory.resolve(location));
            assertEquals(Optional.of(jar), ClientJar.find("1.21.5", railroad, caches));
            assertEquals(Optional.empty(), ClientJar.find("1.21.4", railroad, caches));
            Files.delete(jar);
        }
    }

    @Test
    public void prefersRailroadsOwnJar() throws IOException {
        create(caches.resolve("fabric-loom/1.21.5/minecraft-client.jar"));
        Path own = create(railroad.resolve("minecraft/1.21.5/client.jar"));
        assertEquals(Optional.of(own), ClientJar.find("1.21.5", railroad, caches));
    }

    @Test
    public void ignoresAnUnfinishedDownload() throws IOException {
        create(railroad.resolve("minecraft/1.21.5/client.jar.tmp"));
        assertEquals(Optional.empty(), ClientJar.find("1.21.5", railroad, caches));
    }

    private static Path create(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        return Files.createFile(file);
    }
}
