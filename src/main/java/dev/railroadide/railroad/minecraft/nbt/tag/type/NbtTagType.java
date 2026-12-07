package dev.railroadide.railroad.minecraft.nbt.tag.type;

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
}
