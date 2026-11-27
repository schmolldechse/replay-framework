package dev.voldechse.replayframework.format.internal;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** Input streams for decoding. Not API: the package is internal to the replay format. */
public final class Streams {

    private Streams() {
    }

    /** Counts the bytes read through it. */
    public static final class Counting extends FilterInputStream {
        private long count;

        /** Wraps a stream. */
        public Counting(InputStream delegate) {
            super(delegate);
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                count++;
            }
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            int read = super.read(bytes, offset, length);
            if (read > 0) {
                count += read;
            }
            return read;
        }

        @Override
        public long skip(long length) throws IOException {
            long skipped = super.skip(length);
            count += skipped;
            return skipped;
        }

        @Override
        public boolean markSupported() {
            return false;
        }

        /** The number of bytes read so far. */
        public long count() {
            return count;
        }
    }

    /** Ends after a fixed number of bytes of the underlying stream. */
    public static final class Limited extends FilterInputStream {
        private long remaining;

        /** Wraps a stream and reads at most {@code limit} bytes of it. */
        public Limited(InputStream delegate, long limit) {
            super(delegate);
            this.remaining = limit;
        }

        @Override
        public int read() throws IOException {
            if (remaining == 0L) {
                return -1;
            }
            int value = super.read();
            if (value >= 0) {
                remaining--;
            }
            return value;
        }

        @Override
        public int read(byte[] bytes, int offset, int length) throws IOException {
            if (remaining == 0L) {
                return -1;
            }
            int read = super.read(bytes, offset, (int) Math.min(remaining, length));
            if (read > 0) {
                remaining -= read;
            }
            return read;
        }

        @Override
        public long skip(long length) throws IOException {
            long skipped = super.skip(Math.min(remaining, length));
            remaining -= skipped;
            return skipped;
        }

        @Override
        public int available() throws IOException {
            return (int) Math.min(remaining, super.available());
        }

        @Override
        public void close() {
            // The underlying stream belongs to the caller.
        }

        @Override
        public boolean markSupported() {
            return false;
        }

        /** The number of bytes left. */
        public long remaining() {
            return remaining;
        }
    }
}
