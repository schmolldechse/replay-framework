package dev.voldechse.replayframework.format;

/**
 * The format versions of every artifact kind: the version that is written
 * and the range that is read.
 *
 * <p>See {@code docs/format-versioning.md}. A reader never drops a version it
 * once read: raising {@link Artifact#current()} keeps
 * {@link Artifact#oldestReadable()}, and the reader of each older version
 * stays.</p>
 */
public final class ReplayFormatVersions {

    private ReplayFormatVersions() {
    }

    /** Artifact kinds that carry their own format version. */
    public enum Artifact {
        /** The replay manifest, {@code manifest.json}: the container version. */
        MANIFEST("manifest", 1, 1),
        /** A packet segment, {@code RFS1}. */
        SEGMENT("segment", 5, 5),
        /** A track index, {@code RFI1}. */
        INDEX("index", 3, 3),
        /** A checkpoint, {@code RFC1}. */
        CHECKPOINT("checkpoint", 5, 5);

        private final String label;
        private final int current;
        private final int oldestReadable;

        Artifact(String label, int current, int oldestReadable) {
            this.label = label;
            this.current = current;
            this.oldestReadable = oldestReadable;
        }

        /** The version this framework writes. */
        public int current() {
            return current;
        }

        /** The oldest version this framework reads. */
        public int oldestReadable() {
            return oldestReadable;
        }

        /** Whether this framework reads the given version. */
        public boolean readable(int version) {
            return version >= oldestReadable && version <= current;
        }

        /**
         * Checks that a declared version can be read.
         *
         * @param version the version an artifact declares
         * @throws UnsupportedReplayFormatException when it cannot be read
         */
        public void requireReadable(int version) throws UnsupportedReplayFormatException {
            if (!readable(version)) {
                throw new UnsupportedReplayFormatException(this, version);
            }
        }

        String label() {
            return label;
        }

        String readableDescription() {
            return oldestReadable == current
                    ? "version " + current
                    : "versions " + oldestReadable + " to " + current;
        }
    }
}
