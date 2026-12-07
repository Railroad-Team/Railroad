package dev.railroadide.railroad.minecraft.nbt.snbt;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.facet.detector.ModModule;
import dev.railroadide.railroad.utility.ProjectPathIdentityUtils;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Finds the Minecraft version that an SNBT file is written for, which is the version of its module unless another one
 * was selected for the file.
 */
public final class SnbtTargetVersion {
    private static final String LOCATION = "snbt-versions.json";

    private SnbtTargetVersion() {
    }

    /**
     * Finds the version a file is written for. This can read build files, so call it on a background thread.
     *
     * @param project project containing the file
     * @param file SNBT file
     * @return the ID of the selected version or else of the module's version, or empty if neither is known
     */
    public static Optional<String> find(Project project, Path file) {
        return selected(project, file).or(() -> ofModule(project, file));
    }

    /**
     * Finds the version of the module containing a file. This can read build files, so call it on a background thread.
     *
     * @param project project containing the file
     * @param file SNBT file
     * @return the ID of the version, or empty if it is unknown
     */
    public static Optional<String> ofModule(Project project, Path file) {
        try {
            return ModModule.minecraftVersion(project, file);
        } catch (IOException exception) {
            Railroad.LOGGER.warn("Failed to find the Minecraft version of {}", file, exception);
            return Optional.empty();
        }
    }

    /**
     * Returns the version selected for a file.
     *
     * @param project project that remembers the selection
     * @param file SNBT file
     * @return the ID of the version, or empty if the file uses the version of its module
     */
    public static Optional<String> selected(Project project, Path file) {
        return Optional.ofNullable(selections(project).get(key(project, file)));
    }

    /**
     * Remembers the version a file is written for.
     *
     * @param project project that remembers the selection
     * @param file SNBT file
     * @param version ID of the version, or null to use the version of the file's module
     */
    public static void select(Project project, Path file, @Nullable String version) {
        Map<String, String> versions = new TreeMap<>(selections(project));
        if (version == null) {
            versions.remove(key(project, file));
        } else {
            versions.put(key(project, file), version);
        }

        project.getDataStore().writeJson(LOCATION, new Selections(versions));
    }

    private static Map<String, String> selections(Project project) {
        return project.getDataStore().readJson(LOCATION, Selections.class).map(Selections::versions).orElse(Map.of());
    }

    private static String key(Project project, Path file) {
        Path root = ProjectPathIdentityUtils.normalize(project.getPath());
        Path target = ProjectPathIdentityUtils.normalize(file);
        return (target.startsWith(root) ? root.relativize(target) : target).toString().replace('\\', '/');
    }

    private record Selections(Map<String, String> versions) {
    }
}
