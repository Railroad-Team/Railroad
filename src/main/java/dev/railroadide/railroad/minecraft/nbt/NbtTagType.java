package dev.railroadide.railroad.minecraft.nbt;

public enum NbtTagType {
    END(0),
    BYTE(1),
    SHORT(2),
    INT(3),
    LONG(4),
    FLOAT(5),
    DOUBLE(6),
    BYTE_ARRAY(7),
    STRING(8),
    LIST(9),
    COMPOUND(10),
    INT_ARRAY(11),
    LONG_ARRAY(12);

    private final int id;

    NbtTagType(int id) {
        this.id = id;
    }

    public byte getId() {
        return (byte) id;
    }

    public static void registerDefaults() {
        NbtTagTypeRegistry.register("railroad:end", END.getId(), NbtTag.EndTag.class, _ -> NbtTag.EndTag.readFromNbt());
        NbtTagTypeRegistry.register("railroad:byte", BYTE.getId(), NbtTag.ByteTag.class, NbtTag.ByteTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:short", SHORT.getId(), NbtTag.ShortTag.class, NbtTag.ShortTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:int", INT.getId(), NbtTag.IntTag.class, NbtTag.IntTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:long", LONG.getId(), NbtTag.LongTag.class, NbtTag.LongTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:float", FLOAT.getId(), NbtTag.FloatTag.class, NbtTag.FloatTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:double", DOUBLE.getId(), NbtTag.DoubleTag.class, NbtTag.DoubleTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:byte_array", BYTE_ARRAY.getId(), NbtTag.ByteArrayTag.class, NbtTag.ByteArrayTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:string", STRING.getId(), NbtTag.StringTag.class, NbtTag.StringTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:list", LIST.getId(), NbtTag.ListTag.class, NbtTag.ListTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:compound", COMPOUND.getId(), NbtTag.CompoundTag.class, NbtTag.CompoundTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:int_array", INT_ARRAY.getId(), NbtTag.IntArrayTag.class, NbtTag.IntArrayTag::readFromNbt);
        NbtTagTypeRegistry.register("railroad:long_array", LONG_ARRAY.getId(), NbtTag.LongArrayTag.class, NbtTag.LongArrayTag::readFromNbt);
    }
}
