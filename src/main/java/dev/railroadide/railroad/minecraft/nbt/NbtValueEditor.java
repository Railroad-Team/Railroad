package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import javafx.scene.Node;

/**
 * Edits the value of a single tag in place of its text in the NBT tree. Enter applies the value and Escape discards it.
 *
 * @param <T> edited tag type
 */
public interface NbtValueEditor<T extends NbtTag> {
    /**
     * Returns the control that edits the value.
     *
     * @return the same focusable node on every call
     */
    Node node();

    /**
     * Returns a tag with the entered value.
     *
     * @return tag replacing the edited one, equal to it if nothing changed
     * @throws NbtEditException if the entered value is not valid for the tag type
     */
    T value() throws NbtEditException;
}
