package dev.railroadide.railroad.project.facet.detector;

import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.facet.Facet;
import dev.railroadide.railroad.project.facet.FacetDetector;
import dev.railroadide.railroad.project.facet.FacetManager;
import dev.railroadide.railroad.project.facet.data.ForgeFacetData;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Detects Minecraft Forge mods by searching the modules of a project for {@code META-INF/mods.toml}.
 */
public class ForgeFacetDetector implements FacetDetector<ForgeFacetData> {
    @Override
    public Optional<Facet<ForgeFacetData>> detect(Project project) {
        try {
            for (ModModule module : ModModule.of(project)) {
                Optional<Path> metadata = module.resource("META-INF/mods.toml");
                if (metadata.isEmpty())
                    continue;

                String toml = Files.readString(metadata.get());
                if (NeoforgeFacetDetector.usesNeoforge(module, toml))
                    continue;

                var data = new ForgeFacetData();
                module.readModsToml(toml, data);
                data.setMinecraftVersion(module.minecraftVersion());
                String version = module.dependencyVersion("net.minecraftforge", "forge"::equals);
                if (version != null && version.contains("-")) {
                    data.setForgeVersion(version.split("[-_]", 3)[1]);
                }

                return Optional.of(new Facet<>(FacetManager.FORGE, data));
            }
        } catch (IOException exception) {
            Railroad.LOGGER.error("Failed to read Forge metadata of {}", project.getPath(), exception);
        }

        return Optional.empty();
    }
}
