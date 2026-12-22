package dev.voldechse.replayframework.format;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The named features of the replay format that this framework knows.
 *
 * <p>A manifest lists the features it uses as required or optional.
 * {@link dev.voldechse.replayframework.format.manifest.ReplayManifestCodec}
 * refuses a replay with a required feature it does not know; optional ones
 * are ignored. Feature names are never reused with another meaning; see the
 * feature registry in {@code docs/format-versioning.md}.</p>
 *
 * <p>A feature brings files of its own, tracks of its own, or both. The
 * features of tracks are those of the known
 * {@link dev.voldechse.replayframework.format.track.type.TrackTypes}.</p>
 */
public final class ReplayFeatures {

    /** Recording diagnostics in {@code diagnostics.json}. Optional. */
    public static final String DIAGNOSTICS = "diagnostics";

    /** Every feature with files of its own that this framework understands. */
    public static final Set<String> KNOWN = Set.of(DIAGNOSTICS);

    private static final Pattern NAME = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");
    private static final int MAX_NAME_LENGTH = 64;

    private ReplayFeatures() {
    }

    /**
     * Validates a feature name.
     *
     * @param name feature name
     * @return the name
     * @throws IllegalArgumentException when it is not a valid name
     */
    public static String requireName(String name) {
        Objects.requireNonNull(name, "feature");
        if (name.length() > MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("invalid feature name: " + name);
        }
        return name;
    }
}
