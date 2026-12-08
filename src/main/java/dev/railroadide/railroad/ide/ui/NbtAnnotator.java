package dev.railroadide.railroad.ide.ui;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import javafx.scene.Node;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Adds notes to the rows of an {@link NbtViewerPane}, for NBT whose meaning is known.
 */
@FunctionalInterface
public interface NbtAnnotator {
    /**
     * Creates the note for a tag. This is called on the JavaFX thread whenever a row is drawn, so it must be quick.
     *
     * @param path names and list indexes leading to the tag, without the root's name; empty for the root itself
     * @param tag tag shown in the row
     * @return node to show after the tag's value, or null for no note
     */
    @Nullable
    Node annotate(List<String> path, NbtTag tag);
}
