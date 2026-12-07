package dev.railroadide.railroad.minecraft.nbt.tag;

import dev.railroadide.railroad.minecraft.nbt.NbtEditException;
import dev.railroadide.railroad.minecraft.nbt.tag.type.NbtTagTypeDefinition;
import org.jspecify.annotations.Nullable;

/**
 * A tag whose children can be edited. Indexes follow the order of {@link #children()}. Edits never modify the container
 * itself but return a changed copy.
 */
public interface NbtContainer extends NbtTag {
    /**
     * Returns the number of children.
     *
     * @return child count
     */
    int size();

    /**
     * Returns whether children have names, which must then be unique and used as their {@link #children()} labels.
     *
     * @return true if children are identified by name rather than only by position
     */
    boolean named();

    /**
     * Returns whether a child of the given type can currently be added.
     *
     * @param type type of the prospective child
     * @return whether {@link #insert} accepts tags of the type
     */
    boolean accepts(NbtTagTypeDefinition<?> type);

    /**
     * Returns the child at a position.
     *
     * @param index child position
     * @return child tag
     * @throws IndexOutOfBoundsException if there is no such child
     */
    NbtTag get(int index);

    /**
     * Replaces a child, keeping its name.
     *
     * @param index child position
     * @param child replacement
     * @return changed copy
     * @throws NbtEditException if the container cannot hold the replacement
     */
    NbtContainer set(int index, NbtTag child) throws NbtEditException;

    /**
     * Inserts a child.
     *
     * @param index position of the new child, up to and including {@link #size()}
     * @param name name of the new child, or {@code null} if the container is not {@link #named()}
     * @param child inserted tag
     * @return changed copy
     * @throws NbtEditException if the container cannot hold the child or the name is already used
     */
    NbtContainer insert(int index, @Nullable String name, NbtTag child) throws NbtEditException;

    /**
     * Removes a child.
     *
     * @param index child position
     * @return changed copy
     */
    NbtContainer remove(int index);

    /**
     * Renames a child, keeping its position. Containers that are not {@link #named()} do not support this.
     *
     * @param index child position
     * @param name new name
     * @return changed copy
     * @throws NbtEditException if another child already has the name
     */
    default NbtContainer rename(int index, String name) throws NbtEditException {
        throw new UnsupportedOperationException("Children have no names");
    }
}
