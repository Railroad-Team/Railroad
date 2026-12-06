package dev.railroadide.railroad.minecraft.nbt;

import java.util.function.Function;

/**
 * Describes how a binary tag type is identified, decoded, and presented.
 *
 * @param <T> tag type produced by the reader
 * @param id type ID encoded in binary NBT
 * @param clazz Java class representing the tag
 * @param name display name for the tag type
 * @param readerFunction decodes a tag from a reader positioned at the start of its payload
 * @param display whether this tag type is marked for display
 */
public record NbtTagTypeDefinition<T extends NbtTag>(
    byte id,
    Class<? extends T> clazz,
    String name,
    Function<NbtReader, T> readerFunction,
    boolean display
) {
    /**
     * Creates a tag definition marked for display.
     *
     * @param id type ID encoded in binary NBT
     * @param clazz Java class representing the tag
     * @param name display name for the tag type
     * @param readerFunction decodes a tag from a reader positioned at the start of its payload
     */
    public NbtTagTypeDefinition(byte id, Class<? extends T> clazz, String name, Function<NbtReader, T> readerFunction) {
        this(id, clazz, name, readerFunction, true);
    }
}
