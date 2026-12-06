package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.registry.BasicRegistry;
import dev.railroadide.railroad.registry.Registry;
import org.jetbrains.annotations.ApiStatus;

import java.util.function.Function;

public final class NbtTagTypeRegistry {
    private static final Registry<NbtTagTypeDefinition<?>> REGISTRY =
        new BasicRegistry<>("railroad:nbt_tag_type_definition", NbtTagTypeDefinition.class);

    private NbtTagTypeRegistry() {
    }

    public static NbtTagTypeDefinition<?> findByByteId(byte id) {
        for (NbtTagTypeDefinition<?> definition : REGISTRY.values()) {
            if (definition.id() == id)
                return definition;
        }

        return null;
    }

    @SuppressWarnings("unchecked")
    public static <T extends NbtTag> NbtTagTypeDefinition<T> findByClass(Class<T> clazz) {
        for (NbtTagTypeDefinition<?> definition : REGISTRY.values()) {
            if (definition.clazz().equals(clazz))
                return (NbtTagTypeDefinition<T>) definition;
        }

        return null;
    }

    @ApiStatus.Internal
    public static NbtTagTypeDefinition<?> findByType(NbtTagType type) {
        for (NbtTagTypeDefinition<?> definition : REGISTRY.values()) {
            if (definition.id() == type.getId())
                return definition;
        }

        return null;
    }

    public static <T extends NbtTag> void register(String identifier, byte id, Class<? extends T> clazz, Function<NbtReader, T> readerFunction) {
        String name = clazz.getSimpleName();
        var definition = new NbtTagTypeDefinition<>(id, clazz, name, readerFunction);
        register(identifier, definition);
    }

    public static <T extends NbtTag> void register(String identifier, byte id, Class<? extends T> clazz, Function<NbtReader, T> readerFunction, boolean displayed) {
        String name = clazz.getSimpleName();
        var definition = new NbtTagTypeDefinition<>(id, clazz, name, readerFunction, displayed);
        register(identifier, definition);
    }

    public static void register(String identifier, NbtTagTypeDefinition<?> definition) {
        NbtTagTypeDefinition<?> existing = findByByteId(definition.id());
        if (existing != null)
            throw new IllegalArgumentException("NBT tag type with ID " + definition.id() + " is already registered: " + existing);

        REGISTRY.register(identifier, definition);
    }
}
