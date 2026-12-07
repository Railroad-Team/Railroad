package dev.railroadide.railroad.minecraft.nbt.io;

import java.io.UTFDataFormatException;
import dev.railroadide.railroad.minecraft.nbt.io.exception.NbtWriteException;

import java.io.DataOutputStream;

/**
 * Writes binary NBT payloads to a {@link DataOutputStream}.
 */
public class DataOutputStreamNbtWriter implements NbtWriter {
    private final DataOutputStream dataOutputStream;

    /**
     * Creates a writer that does not close or flush the stream.
     *
     * @param dataOutputStream destination for the payloads
     */
    public DataOutputStreamNbtWriter(DataOutputStream dataOutputStream) {
        this.dataOutputStream = dataOutputStream;
    }

    @Override
    public void writeBoolean(boolean value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeBoolean(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write boolean value", exception);
        }
    }

    @Override
    public void writeByte(byte value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeByte(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write byte value", exception);
        }
    }

    @Override
    public void writeUnsignedByte(int value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeByte(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write unsigned byte value", exception);
        }
    }

    @Override
    public void writeUnsignedByteAsByte(byte value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeByte(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write unsigned byte as byte value", exception);
        }
    }

    @Override
    public void writeShort(short value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeShort(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write short value", exception);
        }
    }

    @Override
    public void writeUnsignedShort(int value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeShort(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write unsigned short value", exception);
        }
    }

    @Override
    public void writeUnsignedShortAsShort(short value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeShort(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write unsigned short as short value", exception);
        }
    }

    @Override
    public void writeChar(char value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeChar(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write char value", exception);
        }
    }

    @Override
    public void writeInt(int value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeInt(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write int value", exception);
        }
    }

    @Override
    public void writeLong(long value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeLong(value);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write long value", exception);
        }
    }

    @Override
    public void writeFloat(float value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeInt(Float.floatToRawIntBits(value));
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write float value", exception);
        }
    }

    @Override
    public void writeDouble(double value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeLong(Double.doubleToRawLongBits(value));
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write double value", exception);
        }
    }

    @Override
    public void writeString(String value) throws NbtWriteException {
        try {
            this.dataOutputStream.writeUTF(value);
        } catch (UTFDataFormatException exception) {
            throw new NbtWriteException("String is longer than 65535 bytes", exception);
        } catch (Exception exception) {
            throw new NbtWriteException("Failed to write string value", exception);
        }
    }
}
