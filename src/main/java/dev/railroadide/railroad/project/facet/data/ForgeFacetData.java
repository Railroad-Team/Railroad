package dev.railroadide.railroad.project.facet.data;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Holds information about the Minecraft Forge configuration for a project facet.
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class ForgeFacetData extends MinecraftModFacetData {
    /**
     * The version of Forge used by the project, without the Minecraft version.
     */
    private String forgeVersion;

    /**
     * Returns the configured Forge version.
     *
     * @return the Forge version, or null when unknown
     */
    @Override
    public String getLoaderVersion() {
        return forgeVersion;
    }
}
