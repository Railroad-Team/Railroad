package dev.railroadide.railroad.project.facet.detector;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.facet.Facet;
import dev.railroadide.railroad.project.facet.FacetDetector;
import dev.railroadide.railroad.project.facet.FacetManager;
import dev.railroadide.railroad.project.facet.data.NeoforgeFacetData;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects NeoForge mods by searching the modules of a project for {@code META-INF/neoforge.mods.toml}, or for the
 * {@code META-INF/mods.toml} used before Minecraft 1.20.5.
 */
public class NeoforgeFacetDetector implements FacetDetector<NeoforgeFacetData> {
    private static final Pattern NEOFORGE_DEPENDENCY = Pattern.compile("(?m)^\\s*modId\\s*=\\s*[\"']neoforge[\"']");
    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)[^+]*(?:\\+(.+))?");
    private static final Pattern SNAPSHOT_VERSION = Pattern.compile("0\\.(\\d+w\\w+)\\..*");
    private static final int FIRST_YEAR_VERSION = 26;

    @Override
    public Optional<Facet<NeoforgeFacetData>> detect(Project project) {
        try {
            for (ModModule module : ModModule.of(project)) {
                Optional<Path> metadata = module.resource("META-INF/neoforge.mods.toml");
                boolean legacy = metadata.isEmpty();
                if (legacy) {
                    metadata = module.resource("META-INF/mods.toml");
                }

                if (metadata.isEmpty())
                    continue;

                String toml = Files.readString(metadata.get());
                if (legacy && !usesNeoforge(module, toml))
                    continue;

                var data = new NeoforgeFacetData();
                module.readModsToml(toml, data);
                data.setNeoforgeVersion(neoforgeVersion(module));
                data.setMinecraftVersion(module.minecraftVersion());
                return Optional.of(new Facet<>(FacetManager.NEOFORGE, data));
            }
        } catch (IOException exception) {
            Railroad.LOGGER.error("Failed to read NeoForge metadata of {}", project.getPath(), exception);
        }

        return Optional.empty();
    }

    /**
     * Returns whether a module with a {@code mods.toml} file, which Forge also uses, is built against NeoForge.
     *
     * @param module the module containing the file
     * @param toml content of the file
     * @return true if the module depends on NeoForge
     */
    public static boolean usesNeoforge(ModModule module, String toml) {
        return neoforgeVersion(module) != null || NEOFORGE_DEPENDENCY.matcher(toml).find();
    }

    /**
     * Finds the NeoForge version a module is built against.
     *
     * @param module the module to inspect
     * @return the version, or null if the module does not depend on NeoForge
     */
    public static @Nullable String neoforgeVersion(ModModule module) {
        return module.dependencyVersion("net.neoforged", name -> name.equals("neoforge") || name.equals("forge"));
    }

    /**
     * Derives the Minecraft version from a NeoForge version, such as 1.21.1 from 21.1.77 and 26.1.2 from 26.1.2.7-beta.
     *
     * @param neoforgeVersion a NeoForge version
     * @return the Minecraft version, or null if the version has an unknown format
     */
    public static @Nullable String minecraftVersion(String neoforgeVersion) {
        if (neoforgeVersion.startsWith("1."))
            return neoforgeVersion.split("-", 2)[0];

        Matcher snapshot = SNAPSHOT_VERSION.matcher(neoforgeVersion);
        if (snapshot.matches())
            return snapshot.group(1);

        Matcher version = VERSION.matcher(neoforgeVersion);
        if (!version.matches())
            return null;

        String release = version.group(1) + "." + version.group(2);
        if (Integer.parseInt(version.group(1)) < FIRST_YEAR_VERSION)
            return "1." + (version.group(2).equals("0") ? version.group(1) : release);

        if (!version.group(3).equals("0")) {
            release += "." + version.group(3);
        }

        return version.group(4) == null ? release : release + "-" + version.group(4);
    }
}
