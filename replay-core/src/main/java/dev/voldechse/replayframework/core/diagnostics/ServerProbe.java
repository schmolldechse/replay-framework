package dev.voldechse.replayframework.core.diagnostics;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Port to the server for recording diagnostics: what the server is and how
 * loaded it was. Implemented by the runtime, because the core knows no
 * Paper API.
 *
 * <p>Both methods may be called from any thread and must not block on the
 * server thread.</p>
 */
public interface ServerProbe {

    /** A probe that knows nothing; diagnostics then contain no load data. */
    ServerProbe NONE = new ServerProbe() {
        @Override
        public ServerInfo info() {
            return ServerInfo.UNKNOWN;
        }

        @Override
        public LoadSample load(long fromNanoTime, long toNanoTime) {
            return LoadSample.EMPTY;
        }
    };

    /** What the server is. */
    ServerInfo info();

    /**
     * The server load between two {@link System#nanoTime()} values.
     *
     * @param fromNanoTime start, inclusive
     * @param toNanoTime end, exclusive
     * @return the ticks that ended in the interval and the latest counts
     */
    LoadSample load(long fromNanoTime, long toNanoTime);

    /**
     * What the server is.
     *
     * @param framework framework version
     * @param minecraftVersion Minecraft version
     * @param server server software and build
     */
    record ServerInfo(String framework, String minecraftVersion, String server) {
        /** Used when the runtime provides no information. */
        public static final ServerInfo UNKNOWN = new ServerInfo("unknown", "unknown", "unknown");

        /** Validates the values. */
        public ServerInfo {
            Objects.requireNonNull(framework, "framework");
            Objects.requireNonNull(minecraftVersion, "minecraftVersion");
            Objects.requireNonNull(server, "server");
        }
    }

    /**
     * Server load in an interval.
     *
     * @param tickNanos durations of the ticks that ended in the interval
     * @param entities entities on the server, last sampled
     * @param chunks loaded chunks, last sampled
     * @param players online players, last sampled
     */
    record LoadSample(long[] tickNanos, OptionalInt entities, OptionalInt chunks, OptionalInt players) {
        /** A sample without data. */
        public static final LoadSample EMPTY = new LoadSample(
                new long[0], OptionalInt.empty(), OptionalInt.empty(), OptionalInt.empty());

        /** Validates and copies the values. */
        public LoadSample {
            tickNanos = Objects.requireNonNull(tickNanos, "tickNanos").clone();
            Objects.requireNonNull(entities, "entities");
            Objects.requireNonNull(chunks, "chunks");
            Objects.requireNonNull(players, "players");
        }

        @Override
        public long[] tickNanos() {
            return tickNanos.clone();
        }
    }
}
