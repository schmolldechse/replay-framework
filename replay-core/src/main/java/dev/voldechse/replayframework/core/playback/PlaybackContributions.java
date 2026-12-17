package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.contribution.DataListener;
import dev.voldechse.replayframework.api.contribution.DataType;
import java.util.Optional;
import java.util.concurrent.Executor;
import net.kyori.adventure.key.Key;

/** What playback needs to know about the plugins that listen to their data. */
public interface PlaybackContributions {

    /** Nobody listens. */
    PlaybackContributions NONE = new PlaybackContributions() {
        @Override
        public Optional<Listening<?>> listening(Key type) {
            return Optional.empty();
        }

        @Override
        public Executor serverThread() {
            return Runnable::run;
        }

        @Override
        public boolean contributable(Object packet) {
            return false;
        }
    };

    /** A type and the plugin's listener for it. */
    record Listening<T>(DataType<T> type, DataListener<T> listener) {
    }

    Optional<Listening<?>> listening(Key type);

    /** Runs what listeners are told, in the order it is given. */
    Executor serverThread();

    /** Whether a listener may send this packet. */
    boolean contributable(Object packet);
}
