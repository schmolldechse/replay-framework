package dev.voldechse.replayframework.format;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Indicates that this framework cannot read an artifact, typically because a
 * newer framework wrote it: its format version is unknown, or the replay
 * requires features this framework does not know.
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
    /** The required features this framework does not know, sorted. */
    private final TreeSet<String> unknownFeatures;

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
        this.unknownFeatures = new TreeSet<>();
    }

    /**
     * Creates the exception for a replay with a readable manifest version that
     * requires unknown features.
     *
     * @param unknownFeatures the required features this framework does not know, not empty
     */
    public UnsupportedReplayFormatException(Set<String> unknownFeatures) {
        super("unsupported replay: it requires unknown features "
                + String.join(", ", new TreeSet<>(unknownFeatures)));
        if (unknownFeatures.isEmpty()) {
            throw new IllegalArgumentException("unknownFeatures must not be empty");
        }
        this.artifact = ReplayFormatVersions.Artifact.MANIFEST;
        this.version = artifact.current();
        this.unknownFeatures = new TreeSet<>(unknownFeatures);
    }

    /** The kind of artifact that could not be read. */
    public ReplayFormatVersions.Artifact artifact() {
        return artifact;
    }

    /** The version the artifact declares. */
    public int version() {
        return version;
    }

    /** The unknown required features, empty when the version is the reason. */
    public Set<String> unknownFeatures() {
        return Collections.unmodifiableSet(unknownFeatures);
    }
}
