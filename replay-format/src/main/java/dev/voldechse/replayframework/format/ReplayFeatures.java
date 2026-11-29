package dev.voldechse.replayframework.format;

import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The named features of the replay format that this framework knows.
 *
 * <p>A manifest lists the features it uses as required or optional. A
 * reader refuses a replay with a required feature it does not know and
 * ignores optional ones. Feature names are never reused with another
 * meaning; see the feature registry in {@code docs/format-versioning.md}.</p>
 */
public final class ReplayFeatures {

    /** Recording diagnostics in {@code diagnostics.json}. Optional. */
    public static final String DIAGNOSTICS = "diagnostics";

    /** Every feature this framework understands. */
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

    /**
     * Returns the required features of a manifest that this framework does
     * not know, in name order.
     *
     * @param manifest the manifest
     * @return unknown required features; empty when the replay can be read
     */
    public static Set<String> unknownRequired(ReplayManifest manifest) {
        Objects.requireNonNull(manifest, "manifest");
        Set<String> unknown = new TreeSet<>(manifest.requiredFeatures());
        unknown.removeAll(KNOWN);
        return Collections.unmodifiableSet(unknown);
    }
}
