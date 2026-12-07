package dev.railroadide.railroad.minecraft.nbt;

import dev.railroadide.railroad.registry.BasicRegistry;
import dev.railroadide.railroad.registry.Registry;
import org.jetbrains.annotations.ApiStatus;

import java.util.function.Function;

/**
 * Registry of tag definitions used to decode binary payloads by type ID and identify tags by Java class. The built-in
 * {@link NbtTagType} definitions are registered when this class is first used.
 */
public final class NbtTagTypeRegistry {
    private static final Registry<NbtTagTypeDefinition<?>> REGISTRY = new BasicRegistry<>(
        "railroad:nbt_tag_type_definition", NbtTagTypeDefinition.class);

    static {
        registerDefaults();
    }

    private NbtTagTypeRegistry() {
    }

    /**
     * Looks up the definition for a type ID read from binary NBT.
     *
     * @param id binary tag type ID
     * @return the matching definition, or {@code null} if the ID is unregistered
     */
    public static NbtTagTypeDefinition<?> findByByteId(byte id) {
        for (NbtTagTypeDefinition<?> definition : REGISTRY.values()) {
            if (definition.id() == id)
                return definition;
        }

        return null;
    }

    /**
     * Looks up a tag definition by its exact Java class.
     *
     * @param <T> tag type to find
     * @param clazz class registered for the tag
     * @return the matching definition, or {@code null} if the class is unregistered
     */
    @SuppressWarnings("unchecked")
    public static <T extends NbtTag> NbtTagTypeDefinition<T> findByClass(Class<T> clazz) {
        for (NbtTagTypeDefinition<?> definition : REGISTRY.values()) {
            if (definition.clazz().equals(clazz))
                return (NbtTagTypeDefinition<T>) definition;
        }

        return null;
    }

    /**
     * Looks up the registered definition with the built-in type's binary ID.
     *
     * @param type built-in tag type
     * @return the matching definition, or {@code null} if the ID is unregistered
     */
    @ApiStatus.Internal
    public static NbtTagTypeDefinition<?> findByType(NbtTagType type) {
        for (NbtTagTypeDefinition<?> definition : REGISTRY.values()) {
            if (definition.id() == type.getId())
                return definition;
        }

        return null;
    }

    /**
     * Registers a tag marked for display, using its simple class name as its display name.
     *
     * @param <T> tag type produced by the reader
     * @param identifier unique registry key
     * @param id type ID encoded in binary NBT
     * @param clazz Java class representing the tag
     * @param readerFunction decodes a tag from a reader positioned at the start of its payload
     * @throws IllegalArgumentException if the identifier is blank or the identifier or binary ID is already registered
     */
    public static <T extends NbtTag> void register(
        String identifier,
        byte id,
        Class<? extends T> clazz,
        Function<NbtReader, T> readerFunction
    ) {
        String name = clazz.getSimpleName();
        var definition = new NbtTagTypeDefinition<>(id, clazz, name, readerFunction);
        register(identifier, definition);
    }

    /**
     * Registers a tag with the given display setting and its simple class name as its display name.
     *
     * @param <T> tag type produced by the reader
     * @param identifier unique registry key
     * @param id type ID encoded in binary NBT
     * @param clazz Java class representing the tag
     * @param readerFunction decodes a tag from a reader positioned at the start of its payload
     * @param displayed whether this tag type is marked for display
     * @throws IllegalArgumentException if the identifier is blank or the identifier or binary ID is already registered
     */
    public static <T extends NbtTag> void register(
        String identifier,
        byte id,
        Class<? extends T> clazz,
        Function<NbtReader, T> readerFunction,
        boolean displayed
    ) {
        String name = clazz.getSimpleName();
        var definition = new NbtTagTypeDefinition<>(id, clazz, name, readerFunction, displayed);
        register(identifier, definition);
    }

    /**
     * Registers a tag definition under a unique key and reserves its binary type ID.
     *
     * @param identifier unique registry key
     * @param definition tag definition to register
     * @throws IllegalArgumentException if the identifier is blank or the identifier or binary ID is already registered
     */
    public static void register(String identifier, NbtTagTypeDefinition<?> definition) {
        NbtTagTypeDefinition<?> existing = findByByteId(definition.id());
        if (existing != null)
            throw new IllegalArgumentException(
                "NBT tag type with ID " + definition.id() + " is already registered: " + existing);

        REGISTRY.register(identifier, definition);
    }

    private static void registerDefaults() {
        registerDefault("end", NbtTagType.END, NbtTag.EndTag.class, _ -> NbtTag.EndTag.readFromNbt());
        registerDefault("byte", NbtTagType.BYTE, NbtTag.ByteTag.class, NbtTag.ByteTag::readFromNbt);
        registerDefault("short", NbtTagType.SHORT, NbtTag.ShortTag.class, NbtTag.ShortTag::readFromNbt);
        registerDefault("int", NbtTagType.INT, NbtTag.IntTag.class, NbtTag.IntTag::readFromNbt);
        registerDefault("long", NbtTagType.LONG, NbtTag.LongTag.class, NbtTag.LongTag::readFromNbt);
        registerDefault("float", NbtTagType.FLOAT, NbtTag.FloatTag.class, NbtTag.FloatTag::readFromNbt);
        registerDefault("double", NbtTagType.DOUBLE, NbtTag.DoubleTag.class, NbtTag.DoubleTag::readFromNbt);
        registerDefault("byte_array", NbtTagType.BYTE_ARRAY, NbtTag.ByteArrayTag.class,
            NbtTag.ByteArrayTag::readFromNbt);
        registerDefault("string", NbtTagType.STRING, NbtTag.StringTag.class, NbtTag.StringTag::readFromNbt);
        registerDefault("list", NbtTagType.LIST, NbtTag.ListTag.class, NbtTag.ListTag::readFromNbt);
        registerDefault("compound", NbtTagType.COMPOUND, NbtTag.CompoundTag.class, NbtTag.CompoundTag::readFromNbt);
        registerDefault("int_array", NbtTagType.INT_ARRAY, NbtTag.IntArrayTag.class, NbtTag.IntArrayTag::readFromNbt);
        registerDefault("long_array", NbtTagType.LONG_ARRAY, NbtTag.LongArrayTag.class,
            NbtTag.LongArrayTag::readFromNbt);
    }

    private static <T extends NbtTag> void registerDefault(
        String name,
        NbtTagType type,
        Class<T> clazz,
        Function<NbtReader, T> readerFunction
    ) {
        register("railroad:" + name,
            new NbtTagTypeDefinition<>(type.getId(), clazz, "railroad.nbt.type." + name, readerFunction));
    }
}
