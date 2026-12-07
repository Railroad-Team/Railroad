package dev.railroadide.railroad.minecraft.nbt.io;

import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtParseException;
import dev.railroadide.railroad.settings.Settings;

import java.io.DataInputStream;

/**
 * Reads binary NBT from a {@link DataInputStream} and enforces the configured nesting limit.
 */
public class DataInputStreamNbtReader implements NbtReader {
    private final DataInputStream inputStream;
    private int depth;

    /**
     * Starts reading at the stream's current position.
     *
     * @param inputStream stream containing the binary NBT payload
     */
    public DataInputStreamNbtReader(DataInputStream inputStream) {
        this.inputStream = inputStream;
    }

    @Override
    public boolean readBoolean() throws NbtParseException {
        try {
            return this.inputStream.readBoolean();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read boolean", exception);
        }
    }

    @Override
    public byte readByte() throws NbtParseException {
        try {
            return this.inputStream.readByte();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read byte", exception);
        }
    }

    @Override
    public int readUnsignedByte() throws NbtParseException {
        try {
            return this.inputStream.readUnsignedByte();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read unsigned byte", exception);
        }
    }

    @Override
    public byte readUnsignedByteAsByte() throws NbtParseException {
        try {
            return (byte) (this.inputStream.readUnsignedByte() & 0xFF);
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read unsigned byte as byte", exception);
        }
    }

    @Override
    public short readShort() throws NbtParseException {
        try {
            return this.inputStream.readShort();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read short", exception);
        }
    }

    @Override
    public int readUnsignedShort() throws NbtParseException {
        try {
            return this.inputStream.readUnsignedShort();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read unsigned short", exception);
        }
    }

    @Override
    public short readUnsignedShortAsShort() throws NbtParseException {
        try {
            return (short) (this.inputStream.readUnsignedShort() & 0xFFFF);
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read unsigned short as short", exception);
        }
    }

    @Override
    public char readChar() throws NbtParseException {
        try {
            return this.inputStream.readChar();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read char", exception);
        }
    }

    @Override
    public int readInt() throws NbtParseException {
        try {
            return this.inputStream.readInt();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read int", exception);
        }
    }

    @Override
    public long readLong() throws NbtParseException {
        try {
            return this.inputStream.readLong();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read long", exception);
        }
    }

    @Override
    public float readFloat() throws NbtParseException {
        try {
            return this.inputStream.readFloat();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read float", exception);
        }
    }

    @Override
    public double readDouble() throws NbtParseException {
        try {
            return this.inputStream.readDouble();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read double", exception);
        }
    }

    @Override
    public String readString() throws NbtParseException {
        try {
            return this.inputStream.readUTF();
        } catch (Exception exception) {
            throw new NbtParseException("Failed to read string", exception);
        }
    }

    @Override
    public void enterNested() throws NbtParseException {
        Integer maxValue = Settings.NBT_MAX_DEPTH.getOrDefaultValue();
        if (++depth > maxValue)
            throw new NbtParseException("Exceeded maximum NBT depth of " + maxValue);
    }

    @Override
    public void exitNested() throws NbtParseException {
        if (depth > 0) {
            depth--;
        } else
            throw new NbtParseException("Cannot exit nested structure when not in a nested structure");

    }

    @Override
    public int readLength(int bytesPerElement) throws NbtParseException {
        int length = readInt();
        if (length < 0)
            throw new NbtParseException("Negative length encountered: " + length);

        try {
            if ((long) length * bytesPerElement > inputStream.available())
                throw new NbtParseException("Length exceeds available data: " + length);
        } catch (Exception exception) {
            throw new NbtParseException("Failed to check available data for length", exception);
        }

        return length;
    }
}
