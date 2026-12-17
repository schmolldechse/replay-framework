package dev.voldechse.replayframework.api.contribution;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * How a plugin writes and reads its own values.
 *
 * @param <T> the value
 * @since 1.0
 */
public interface DataCodec<T> {

    /**
     * @param value the value to write
     * @param output takes its bytes
     * @throws IOException when the value can not be written
     * @since 1.0
     */
    void write(T value, DataOutput output) throws IOException;

    /**
     * @param input the bytes of one value
     * @param version the version of the {@link DataType} the value was written with
     * @return the value
     * @throws IOException when the bytes do not hold a value
     * @since 1.0
     */
    T read(DataInput input, int version) throws IOException;
}
