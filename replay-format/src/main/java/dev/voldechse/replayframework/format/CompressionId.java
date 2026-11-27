package dev.voldechse.replayframework.format;

/**
 * Compression of the frame body of segments and checkpoints. The wire codes
 * are explicit values, never enum ordinals.
 */
public enum CompressionId {
    /** Zstandard stream containing the uncompressed frame records. */
    ZSTD(1);

    private final int wireCode;

    CompressionId(int wireCode) {
        this.wireCode = wireCode;
    }

    /**
     * Returns the stable persisted compression code.
     *
     * @return compression wire code
     */
    public int wireCode() {
        return wireCode;
    }

    /**
     * Resolves a persisted compression code.
     *
     * @param wireCode persisted code
     * @return matching compression
     * @throws IllegalArgumentException when the code is unknown
     */
    public static CompressionId fromWireCode(int wireCode) {
        for (CompressionId compressionId : values()) {
            if (compressionId.wireCode == wireCode) {
                return compressionId;
            }
        }
        throw new IllegalArgumentException("unknown compression wire code: " + wireCode);
    }
}
