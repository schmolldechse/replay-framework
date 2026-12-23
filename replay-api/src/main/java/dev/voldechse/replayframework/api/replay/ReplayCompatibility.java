package dev.voldechse.replayframework.api.replay;

import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.Collections;

/**
 * Whether this server can play a replay, and if not, why.
 *
 * <p>A replay is playable when its format is supported, the active adapter is
 * the one it was recorded with and plays recordings of its protocol, and the
 * store that holds its files is configured on this server and answers. Every
 * other result names what is missing, so a replay browser can say why a replay
 * cannot be played before a viewer tries. See {@code docs/format-versioning.md}.</p>
 */
public sealed interface ReplayCompatibility {

    /** {@return whether the replay can be played} */
    default boolean playable() {
        return this instanceof Playable;
    }

    /** {@return a short English explanation for logs and messages} */
    String describe();

    /** The replay can be played. */
    record Playable() implements ReplayCompatibility {
        @Override
        public String describe() {
            return "playable";
        }
    }

    /**
     * The replay is written in a format version this framework cannot read.
     *
     * @param version the format version of the replay
     * @param newestSupported the newest format version this framework reads
     */
    record UnsupportedFormat(int version, int newestSupported) implements ReplayCompatibility {
        @Override
        public String describe() {
            return "the replay uses format version " + version
                    + "; this framework reads up to " + newestSupported;
        }
    }

    /**
     * The replay requires features this framework does not know.
     *
     * @param features the unknown required features, in name order
     */
    record UnknownRequiredFeatures(SortedSet<String> features) implements ReplayCompatibility {
        /** Validates and copies the features. */
        public UnknownRequiredFeatures {
            Objects.requireNonNull(features, "features");
            if (features.isEmpty()) {
                throw new IllegalArgumentException("features must not be empty");
            }
            features = Collections.unmodifiableSortedSet(new TreeSet<>(features));
        }

        /**
         * Creates the result from any set of feature names.
         *
         * @param features the features this server does not know
         * @return the result, with the names in alphabetical order
         */
        public static UnknownRequiredFeatures of(Set<String> features) {
            return new UnknownRequiredFeatures(new TreeSet<>(features));
        }

        @Override
        public String describe() {
            return "the replay requires unknown features " + String.join(", ", features);
        }
    }

    /**
     * No adapter for the replay's Minecraft version is active on this server.
     *
     * @param adapterId the adapter the replay was recorded with
     * @param protocolVersion the protocol version the replay was recorded with
     */
    record AdapterMissing(String adapterId, int protocolVersion) implements ReplayCompatibility {
        /** Validates the adapter identity. */
        public AdapterMissing {
            Objects.requireNonNull(adapterId, "adapterId");
        }

        @Override
        public String describe() {
            return "the replay needs adapter " + adapterId + " (protocol " + protocolVersion
                    + "), which is not active on this server";
        }
    }

    /**
     * The replay's adapter is active, but the server speaks another protocol
     * than the one that recorded the replay, as after some hotfixes, and the
     * adapter was not tested with both. Items or blocks could be wrong, so
     * the replay is not played.
     *
     * @param recordedProtocol the protocol version the replay was recorded with
     * @param serverProtocol the protocol version of this server
     * @since 1.0
     */
    record ProtocolUntested(int recordedProtocol, int serverProtocol) implements ReplayCompatibility {
        @Override
        public String describe() {
            return "the replay was recorded with protocol " + recordedProtocol + ", this server has protocol "
                    + serverProtocol + "; this version of the framework was not tested with recordings of both";
        }
    }

    /**
     * The replay's adapter is active, but cannot play this replay.
     *
     * @param reason what does not match
     */
    record AdapterMismatch(String reason) implements ReplayCompatibility {
        /** Validates the reason. */
        public AdapterMismatch {
            Objects.requireNonNull(reason, "reason");
        }

        @Override
        public String describe() {
            return "the active adapter cannot play the replay: " + reason;
        }
    }

    /**
     * The store that holds the replay's files is not configured on this
     * server. The replay can neither be played nor deleted from here.
     *
     * @param storeId the identity of the store, as its {@code store.json} names it
     * @since 1.0
     */
    record StoreMissing(String storeId) implements ReplayCompatibility {
        /** Validates the store identity. */
        public StoreMissing {
            Objects.requireNonNull(storeId, "storeId");
        }

        @Override
        public String describe() {
            return "the replay lies in store " + storeId + ", which is not configured on this server";
        }
    }

    /**
     * The store that holds the replay's files does not answer now. The replay
     * can be played and deleted again when it does.
     *
     * @param storeId the identity of the store, as its {@code store.json} names it
     * @since 1.0
     */
    record StoreUnreachable(String storeId) implements ReplayCompatibility {
        /** Validates the store identity. */
        public StoreUnreachable {
            Objects.requireNonNull(storeId, "storeId");
        }

        @Override
        public String describe() {
            return "the replay lies in store " + storeId + ", which cannot be reached now";
        }
    }
}
