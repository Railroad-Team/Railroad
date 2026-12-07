package dev.railroadide.railroad.minecraft.nbt.tag.type;

import dev.railroadide.railroad.minecraft.nbt.NbtValueEditor;
import dev.railroadide.railroad.minecraft.nbt.TextNbtValueEditor;
import org.jspecify.annotations.Nullable;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import dev.railroadide.railroad.minecraft.nbt.io.NbtReader;
import dev.railroadide.railroad.minecraft.nbt.tag.NbtTag;
import dev.railroadide.railroad.minecraft.nbt.tag.impl.*;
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
     * Returns the definition of a tag's type.
     *
     * @param tag tag of a registered type
     * @return definition registered for the tag's exact class
     * @throws IllegalArgumentException if the type is unregistered
     */
    public static NbtTagTypeDefinition<?> findByTag(NbtTag tag) {
        NbtTagTypeDefinition<?> definition = findByClass(tag.getClass());
        if (definition == null)
            throw new IllegalArgumentException("Unregistered NBT tag type: " + tag.getClass().getName());

        return definition;
    }

    /**
     * Returns every registered definition.
     *
     * @return registered definitions
     */
    public static List<NbtTagTypeDefinition<?>> values() {
        return REGISTRY.values();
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
        var definition = new NbtTagTypeDefinition<T>(id, clazz, name, readerFunction, displayed, null, null);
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
        registerDefault("end", NbtTagType.END, EndTag.class, _ -> EndTag.readFromNbt(), null, null);
        registerDefault("byte", NbtTagType.BYTE, ByteTag.class, ByteTag::readFromNbt,
            tag -> TextNbtValueEditor.integer(tag.value(), Byte.MIN_VALUE, Byte.MAX_VALUE,
                value -> new ByteTag(value.byteValue())),
            () -> new ByteTag((byte) 0));
        registerDefault("short", NbtTagType.SHORT, ShortTag.class, ShortTag::readFromNbt,
            tag -> TextNbtValueEditor.integer(tag.value(), Short.MIN_VALUE, Short.MAX_VALUE,
                value -> new ShortTag(value.shortValue())),
            () -> new ShortTag((short) 0));
        registerDefault("int", NbtTagType.INT, IntTag.class, IntTag::readFromNbt,
            tag -> TextNbtValueEditor.integer(tag.value(), Integer.MIN_VALUE, Integer.MAX_VALUE,
                value -> new IntTag(value.intValue())),
            () -> new IntTag(0));
        registerDefault("long", NbtTagType.LONG, LongTag.class, LongTag::readFromNbt,
            tag -> TextNbtValueEditor.integer(tag.value(), Long.MIN_VALUE, Long.MAX_VALUE,
                value -> new LongTag(value)),
            () -> new LongTag(0));
        registerDefault("float", NbtTagType.FLOAT, FloatTag.class, FloatTag::readFromNbt,
            tag -> TextNbtValueEditor.decimal(String.valueOf(tag.value()),
                text -> new FloatTag(Float.parseFloat(text))),
            () -> new FloatTag(0));
        registerDefault("double", NbtTagType.DOUBLE, DoubleTag.class, DoubleTag::readFromNbt,
            tag -> TextNbtValueEditor.decimal(String.valueOf(tag.value()),
                text -> new DoubleTag(Double.parseDouble(text))),
            () -> new DoubleTag(0));
        registerDefault("byte_array", NbtTagType.BYTE_ARRAY, ByteArrayTag.class, ByteArrayTag::readFromNbt, null,
            () -> new ByteArrayTag(new byte[0]));
        registerDefault("string", NbtTagType.STRING, StringTag.class, StringTag::readFromNbt,
            TextNbtValueEditor::string, () -> new StringTag(""));
        registerDefault("list", NbtTagType.LIST, ListTag.class, ListTag::readFromNbt, null,
            () -> new ListTag(NbtTagType.END.getId(), List.of()));
        registerDefault("compound", NbtTagType.COMPOUND, CompoundTag.class, CompoundTag::readFromNbt, null,
            () -> new CompoundTag(Map.of()));
        registerDefault("int_array", NbtTagType.INT_ARRAY, IntArrayTag.class, IntArrayTag::readFromNbt, null,
            () -> new IntArrayTag(new int[0]));
        registerDefault("long_array", NbtTagType.LONG_ARRAY, LongArrayTag.class, LongArrayTag::readFromNbt, null,
            () -> new LongArrayTag(new long[0]));
    }

    private static <T extends NbtTag> void registerDefault(
        String name,
        NbtTagType type,
        Class<T> clazz,
        Function<NbtReader, T> readerFunction,
        @Nullable Function<T, NbtValueEditor<T>> editor,
        @Nullable Supplier<T> defaultValueSupplier
    ) {
        register("railroad:" + name, new NbtTagTypeDefinition<>(type.getId(), clazz, "railroad.nbt.type." + name,
            readerFunction, true, editor, defaultValueSupplier));
    }
}
