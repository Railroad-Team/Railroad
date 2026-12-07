package dev.railroadide.railroad.project.facet.data;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Holds information about the NeoForge configuration for a project facet.
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class NeoforgeFacetData extends MinecraftModFacetData {
    /**
     * The version of NeoForge used by the project.
     */
    private String neoforgeVersion;

    /**
     * Returns the configured NeoForge version.
     *
     * @return the NeoForge version, or null when unknown
     */
    @Override
    public String getLoaderVersion() {
        return neoforgeVersion;
    }
}
