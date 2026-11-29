package dev.voldechse.replayframework.format;

import java.util.Objects;

/**
 * Indicates that an artifact is written in a format version this framework
 * cannot read, typically because a newer framework wrote it.
 *
 * <p>It extends {@link CorruptReplayArtifactException} so that every reader
 * keeps refusing the artifact, but it is not a sign of damage: a newer
 * framework can read it. Callers that report the reason to a user check for
 * this type first.</p>
 */
public final class UnsupportedReplayFormatException extends CorruptReplayArtifactException {

    /** The kind of artifact that could not be read. */
    private final ReplayFormatVersions.Artifact artifact;
    /** The version the artifact declares. */
    private final int version;

    /**
     * Creates the exception for one artifact kind and the version it declares.
     *
     * @param artifact the kind of artifact
     * @param version the version the artifact declares
     */
    public UnsupportedReplayFormatException(ReplayFormatVersions.Artifact artifact, int version) {
        super("unsupported " + Objects.requireNonNull(artifact, "artifact").label()
                + " format version " + version + "; this framework reads "
                + artifact.readableDescription());
        this.artifact = artifact;
        this.version = version;
    }

    /** The kind of artifact that could not be read. */
    public ReplayFormatVersions.Artifact artifact() {
        return artifact;
    }

    /** The version the artifact declares. */
    public int version() {
        return version;
    }
}
