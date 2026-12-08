package dev.railroadide.railroad.minecraft.region;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.railroadide.railroad.config.ConfigHandler;
import dev.railroadide.railroad.project.minecraft.pistonmeta.Download;
import dev.railroadide.railroad.project.minecraft.pistonmeta.Downloads;
import dev.railroadide.railroad.switchboard.SwitchboardRepositories;
import dev.railroadide.railroad.switchboard.pojo.MinecraftVersion;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Finds or downloads Minecraft client jars, which contain the game's textures and models.
 */
public final class ClientJar {
    private ClientJar() {
    }

    /**
     * Looks for a client jar that Railroad or a mod loader's Gradle plugin has already downloaded.
     *
     * @param version Minecraft version, such as {@code 1.21.5}
     * @return existing client jar, or empty if there is none
     */
    public static Optional<Path> find(String version) {
        String gradleHome = System.getenv("GRADLE_USER_HOME");
        Path gradle = gradleHome == null
            ? Path.of(System.getProperty("user.home"), ".gradle")
            : Path.of(gradleHome);
        return find(version, ConfigHandler.getConfigDirectory(), gradle.resolve("caches"));
    }

    /**
     * Looks for an already downloaded client jar in the given directories.
     *
     * @param version Minecraft version, such as {@code 1.21.5}
     * @param railroad Railroad's config directory
     * @param caches Gradle's {@code caches} directory
     * @return existing client jar, or empty if there is none
     */
    public static Optional<Path> find(String version, Path railroad, Path caches) {
        return Stream.of(
            // Railroad
            railroad.resolve("minecraft/" + version + "/client.jar"),
            // Fabric
            caches.resolve("fabric-loom/" + version + "/minecraft-client.jar"),
            // NeoForge
            caches.resolve("neoformruntime/artifacts/minecraft_" + version + "_client.jar"),
            // Forge, newer and older versions of its Gradle plugin
            caches.resolve("minecraftforge/forgegradle/mavenizer/caches/minecraft_tasks/" + version + "/client.jar"),
            caches.resolve("forge_gradle/minecraft_repo/versions/" + version + "/client.jar"))
            .filter(Files::isRegularFile).findFirst();
    }

    /**
     * Downloads a client jar from Mojang into Railroad's config directory, where {@link #find(String)} will find it.
     * This blocks until the download is complete.
     *
     * @param version Minecraft version, such as {@code 1.21.5}
     * @return downloaded client jar
     * @throws IOException if the version is unknown or the download fails or is incomplete
     */
    public static Path download(String version) throws IOException {
        MinecraftVersion minecraft = SwitchboardRepositories.MINECRAFT.getVersion(version).join()
            .orElseThrow(() -> new IOException("Unknown Minecraft version: " + version));

        JsonObject details;
        try (var reader = new InputStreamReader(URI.create(minecraft.url()).toURL().openStream(),
            StandardCharsets.UTF_8)) {
            details = JsonParser.parseReader(reader).getAsJsonObject();
        }

        Download client = Downloads.fromJson(details.getAsJsonObject("downloads")).client();

        Path folder = ConfigHandler.getConfigDirectory().resolve("minecraft/" + version);
        Path temporary = client.downloadToPath(folder, "client.jar.tmp");
        long size = Files.size(temporary);
        if (size != client.size())
            throw new IOException("The download is incomplete: " + temporary + " (" + size + " bytes, expected "
                + client.size() + ")");

        return Files.move(temporary, folder.resolve("client.jar"), StandardCopyOption.REPLACE_EXISTING);
    }
}
