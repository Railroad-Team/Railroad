package dev.railroadide.railroad.minecraft.nbt;

import java.util.ArrayList;
import java.util.List;

/**
 * Locates a tag in an {@link NbtDocument} by the child index to follow at each level below the root.
 *
 * @param indexes child indexes from the root down, empty for the root itself
 */
public record NbtPath(List<Integer> indexes) {
    /**
     * Path of the document's root tag.
     */
    public static final NbtPath ROOT = new NbtPath(List.of());

    /**
     * Copies the indexes.
     *
     * @param indexes child indexes from the root down, empty for the root itself
     */
    public NbtPath {
        indexes = List.copyOf(indexes);
    }

    /**
     * Returns the path of a child of this tag.
     *
     * @param index position of the child
     * @return child path
     */
    public NbtPath child(int index) {
        List<Integer> child = new ArrayList<>(indexes);
        child.add(index);
        return new NbtPath(child);
    }

    /**
     * Returns the path of the tag containing this one.
     *
     * @return parent path
     * @throws IllegalStateException if this is the root
     */
    public NbtPath parent() {
        if (indexes.isEmpty())
            throw new IllegalStateException("The root has no parent");

        return new NbtPath(indexes.subList(0, indexes.size() - 1));
    }

    /**
     * Returns the position of this tag in its parent.
     *
     * @return last index
     * @throws IllegalStateException if this is the root
     */
    public int index() {
        if (indexes.isEmpty())
            throw new IllegalStateException("The root has no index");

        return indexes.getLast();
    }
}
