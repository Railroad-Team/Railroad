package dev.railroadide.railroad.project.facet.detector;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.railroadide.railroad.Railroad;
import dev.railroadide.railroad.gradle.model.GradleBuildModel;
import dev.railroadide.railroad.plugin.spi.dto.Project;
import dev.railroadide.railroad.project.facet.Facet;
import dev.railroadide.railroad.project.facet.FacetDetector;
import dev.railroadide.railroad.project.facet.FacetManager;
import dev.railroadide.railroad.project.facet.data.FabricFacetData;
import dev.railroadide.railroadplugin.dto.FabricDataModel;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Detects Fabric mods by searching the modules of a project for {@code fabric.mod.json}.
 */
public class FabricFacetDetector implements FacetDetector<FabricFacetData> {
    @Override
    public Optional<Facet<FabricFacetData>> detect(Project project) {
        try {
            for (ModModule module : ModModule.of(project)) {
                Optional<Path> metadata = module.resource("fabric.mod.json");
                if (metadata.isEmpty())
                    continue;

                try {
                    return Optional.of(new Facet<>(FacetManager.FABRIC, read(project, module, metadata.get())));
                } catch (IOException | RuntimeException exception) {
                    Railroad.LOGGER.error("Failed to read Fabric metadata {}", metadata.get(), exception);
                }
            }
        } catch (IOException exception) {
            Railroad.LOGGER.error("Failed to list the modules of {}", project.getPath(), exception);
        }

        return Optional.empty();
    }

    private static FabricFacetData read(Project project, ModModule module, Path metadata) throws IOException {
        JsonObject json = Railroad.GSON.fromJson(Files.readString(metadata), JsonObject.class);
        var data = new FabricFacetData();
        data.setModId(module.expand(text(json.get("id"))));
        data.setVersion(module.expand(text(json.get("version"))));
        data.setDisplayName(json.has("name") ? module.expand(text(json.get("name"))) : data.getModId());
        data.setDescription(module.expand(text(json.get("description"))));
        data.setAuthors(module.expand(text(json.get("authors"))));
        data.setContributors(module.expand(text(json.get("contributors"))));
        data.setLicense(module.expand(text(json.get("license"))));
        data.setIconPath(module.expand(text(json.get("icon"))));
        JsonObject contact = json.has("contact") ? json.getAsJsonObject("contact") : new JsonObject();
        data.setWebsiteUrl(module.expand(text(contact.get("homepage"))));
        data.setSourceUrl(module.expand(text(contact.get("sources"))));
        data.setIssuesUrl(module.expand(text(contact.get("issues"))));

        data.setMinecraftVersion(module.minecraftVersion());
        data.setFabricLoaderVersion(module.dependencyVersion("net.fabricmc", "fabric-loader"::equals));
        data.setFabricApiVersion(module.dependencyVersion("net.fabricmc.fabric-api", "fabric-api"::equals));
        if (module.model() != null) {
            project.getGradleManager().getGradleModelService().getCachedModel().map(GradleBuildModel::fabricData)
                .ifPresent(model -> readBuildTools(model, data));
        }

        return data;
    }

    private static void readBuildTools(FabricDataModel model, FabricFacetData data) {
        data.setYarnMappingsVersion(model.mappingsVersion());
        if (model.loomVersion() != null) {
            data.setLoomVersion(model.loomVersion().version());
            data.setArchitecturyLoom(model.loomVersion().isArchitecturyLoom());
        }
    }

    /**
     * Reads a value that may be text, an object with a name, or a list or size map of either.
     */
    private static String text(@Nullable JsonElement element) {
        if (element == null || element.isJsonNull())
            return "";

        if (element.isJsonArray())
            return element.getAsJsonArray().asList().stream().map(FabricFacetDetector::text)
                .collect(Collectors.joining(", "));

        if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            return object.has("name")
                ? text(object.get("name"))
                : object.asMap().values().stream().findFirst().map(FabricFacetDetector::text).orElse("");
        }

        return element.getAsString();
    }
}
