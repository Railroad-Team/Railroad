package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.localization.L18n;
import dev.railroadide.railroad.minecraft.nbt.io.DataOutputStreamNbtWriter;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtWriteException;
import java.io.DataOutputStream;
import java.io.OutputStream;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtContainer;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * Owns the root of an edited NBT document and its undo history. Tags are never modified: every change builds a new root
 * that shares the untouched tags with the previous one. Names and tags that cannot be encoded are refused. Not
 * thread-safe.
 */
public final class NbtDocument {
    private final Consumer<NbtTag> changeHandler;
    private final Deque<NbtTag> undoHistory = new ArrayDeque<>();
    private final Deque<NbtTag> redoHistory = new ArrayDeque<>();
    private NbtTag root;

    /**
     * Creates a document with an empty history.
     *
     * @param root initial root tag
     * @param changeHandler receives the new root of every change, undo and redo before the document adopts it, and
     *            refuses it by throwing {@link NbtEditException}
     */
    public NbtDocument(NbtTag root, Consumer<NbtTag> changeHandler) {
        this.root = Objects.requireNonNull(root, "root");
        this.changeHandler = Objects.requireNonNull(changeHandler, "changeHandler");
    }

    /**
     * Returns the current root.
     *
     * @return root tag
     */
    public NbtTag root() {
        return root;
    }

    /**
     * Returns the tag at a path.
     *
     * @param path location of the tag
     * @return current tag at that location
     * @throws IllegalArgumentException if the path leads through a tag that is not a container
     * @throws IndexOutOfBoundsException if a container on the path has no such child
     */
    public NbtTag get(NbtPath path) {
        NbtTag tag = root;
        for (int index : path.indexes()) {
            tag = container(tag).get(index);
        }

        return tag;
    }

    /**
     * Replaces a tag, keeping its name and position.
     *
     * @param path location of the replaced tag
     * @param tag replacement
     * @throws NbtEditException if the change is refused
     */
    public void replace(NbtPath path, NbtTag tag) throws NbtEditException {
        requireWritable(null, tag);
        change(path, _ -> tag);
    }

    /**
     * Inserts a tag into a container.
     *
     * @param parent location of the container
     * @param index position of the new tag, up to and including the container's size
     * @param name name of the new tag, or {@code null} if the container's children have no names
     * @param tag inserted tag
     * @throws NbtEditException if the change is refused
     */
    public void insert(NbtPath parent, int index, @Nullable String name, NbtTag tag) throws NbtEditException {
        requireWritable(name, tag);
        change(parent, container -> container(container).insert(index, name, tag));
    }

    /**
     * Removes a tag from its container.
     *
     * @param path location of the removed tag
     * @throws NbtEditException if the change is refused
     */
    public void remove(NbtPath path) throws NbtEditException {
        change(path.parent(), container -> container(container).remove(path.index()));
    }

    /**
     * Renames a tag, keeping its position.
     *
     * @param path location of the renamed tag
     * @param name new name
     * @throws NbtEditException if the change is refused
     */
    public void rename(NbtPath path, String name) throws NbtEditException {
        requireWritable(name, null);
        change(path.parent(), container -> container(container).rename(path.index(), name));
    }

    /**
     * Returns whether there is a change to undo.
     *
     * @return true if {@link #undo()} has an effect
     */
    public boolean canUndo() {
        return !undoHistory.isEmpty();
    }

    /**
     * Returns whether there is an undone change to redo.
     *
     * @return true if {@link #redo()} has an effect
     */
    public boolean canRedo() {
        return !redoHistory.isEmpty();
    }

    /**
     * Reverts the latest change, if any.
     *
     * @throws NbtEditException if the previous root is refused
     */
    public void undo() throws NbtEditException {
        step(undoHistory, redoHistory);
    }

    /**
     * Applies the latest undone change again, if any.
     *
     * @throws NbtEditException if the next root is refused
     */
    public void redo() throws NbtEditException {
        step(redoHistory, undoHistory);
    }

    private void step(Deque<NbtTag> from, Deque<NbtTag> to) {
        if (from.isEmpty())
            return;

        changeHandler.accept(from.peek());
        to.push(root);
        root = from.pop();
    }

    private void change(NbtPath path, UnaryOperator<NbtTag> edit) {
        NbtTag changed = rebuild(root, path, 0, edit);
        changeHandler.accept(changed);
        undoHistory.push(root);
        redoHistory.clear();
        root = changed;
    }

    private static NbtTag rebuild(NbtTag tag, NbtPath path, int depth, UnaryOperator<NbtTag> edit) {
        if (depth == path.indexes().size())
            return edit.apply(tag);

        NbtContainer container = container(tag);
        int index = path.indexes().get(depth);
        return container.set(index, rebuild(container.get(index), path, depth + 1, edit));
    }

    private static void requireWritable(@Nullable String name, @Nullable NbtTag tag) {
        var writer = new DataOutputStreamNbtWriter(new DataOutputStream(OutputStream.nullOutputStream()));
        try {
            if (name != null) {
                writer.writeString(name);
            }

            if (tag != null) {
                tag.write(writer);
            }
        } catch (NbtWriteException exception) {
            throw new NbtEditException(L18n.localize("railroad.nbt.edit.cannot_save", exception.getMessage()),
                exception);
        }
    }

    private static NbtContainer container(NbtTag tag) {
        if (tag instanceof NbtContainer container)
            return container;

        throw new IllegalArgumentException("Not a container: " + tag.getClass().getName());
    }
}
