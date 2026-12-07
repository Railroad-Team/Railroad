package dev.railroadide.railroad.minecraft.nbt.snbt;

import org.jspecify.annotations.Nullable;

/**
 * How tags are written as SNBT.
 *
 * @param prettyPrint whether to spread compounds and lists over indented lines
 * @param version ID of the Minecraft version that should be able to read the text, or null to use the newest syntax
 */
public record SnbtFormat(boolean prettyPrint, @Nullable String version) {
    /**
     * Creates a format that uses the newest syntax.
     *
     * @param prettyPrint whether to spread compounds and lists over indented lines
     */
    public SnbtFormat(boolean prettyPrint) {
        this(prettyPrint, null);
    }

    /**
     * Returns whether the text may use version-dependent syntax.
     *
     * @param syntax the syntax to use
     * @return true if the version can read the syntax
     */
    public boolean allows(SnbtSyntax syntax) {
        return version == null || syntax.isReadableBy(version);
    }
}
