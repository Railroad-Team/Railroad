package dev.railroadide.railroad.minecraft.nbt;

import java.util.function.Function;

public record NbtTagTypeDefinition<T extends NbtTag>(
    byte id,
    Class<? extends T> clazz,
    String name,
    Function<NbtReader, T> readerFunction,
    boolean display
) {
    public NbtTagTypeDefinition(byte id, Class<? extends T> clazz, String name, Function<NbtReader, T> readerFunction) {
        this(id, clazz, name, readerFunction, true);
    }
}
