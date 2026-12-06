package dev.railroadide.railroad.minecraft.nbt;

/**
 * Built-in NBT tag types and their binary identifiers.
 */
public enum NbtTagType {
    /**
     * End marker terminating a compound.
     */
    END(0),
    /**
     * Signed 8-bit integer.
     */
    BYTE(1),
    /**
     * Signed 16-bit integer.
     */
    SHORT(2),
    /**
     * Signed 32-bit integer.
     */
    INT(3),
    /**
     * Signed 64-bit integer.
     */
    LONG(4),
    /**
     * Single-precision floating-point value.
     */
    FLOAT(5),
    /**
     * Double-precision floating-point value.
     */
    DOUBLE(6),
    /**
     * Length-prefixed array of bytes.
     */
    BYTE_ARRAY(7),
    /**
     * Length-prefixed modified UTF-8 string.
     */
    STRING(8),
    /**
     * Sequence of unnamed tags with a shared type ID.
     */
    LIST(9),
    /**
     * Sequence of named tags terminated by an end marker.
     */
    COMPOUND(10),
    /**
     * Length-prefixed array of 32-bit integers.
     */
    INT_ARRAY(11),
    /**
     * Length-prefixed array of 64-bit integers.
     */
    LONG_ARRAY(12);

    private final int id;

    NbtTagType(int id) {
        this.id = id;
    }

    /**
     * Returns the identifier used for this type in binary NBT.
     *
     * @return the encoded tag type ID
     */
    public byte getId() {
        return (byte) id;
    }

    /**
     * Registers the built-in tag definitions and their binary payload readers with {@link NbtTagTypeRegistry}.
     *
     * @throws IllegalArgumentException if a built-in identifier or binary ID is already registered
     */
    public static void registerDefaults() {
        NbtTagTypeRegistry.register("railroad:end", END.getId(), NbtTag.EndTag.class, _ -> NbtTag.EndTag.readFromNbt());
        NbtTagTypeRegistry.register("railroad:byte", BYTE.getId(), NbtTag.ByteTag.class, NbtTag.ByteTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:short", SHORT.getId(), NbtTag.ShortTag.class,
            NbtTag.ShortTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:int", INT.getId(), NbtTag.IntTag.class, NbtTag.IntTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:long", LONG.getId(), NbtTag.LongTag.class, NbtTag.LongTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:float", FLOAT.getId(), NbtTag.FloatTag.class,
            NbtTag.FloatTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:double", DOUBLE.getId(), NbtTag.DoubleTag.class,
            NbtTag.DoubleTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:byte_array", BYTE_ARRAY.getId(), NbtTag.ByteArrayTag.class,
            NbtTag.ByteArrayTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:string", STRING.getId(), NbtTag.StringTag.class,
            NbtTag.StringTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:list", LIST.getId(), NbtTag.ListTag.class, NbtTag.ListTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:compound", COMPOUND.getId(), NbtTag.CompoundTag.class,
            NbtTag.CompoundTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:int_array", INT_ARRAY.getId(), NbtTag.IntArrayTag.class,
            NbtTag.IntArrayTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:long_array", LONG_ARRAY.getId(), NbtTag.LongArrayTag.class,
            NbtTag.LongArrayTag::readFromNbt);
    }
}
