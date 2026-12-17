package dev.voldechse.replayframework.api.contribution;

import java.util.List;
import java.util.function.Supplier;
import org.bukkit.plugin.Plugin;

/**
 * Lets plugins add content to recordings.
 *
 * <p>Contributed packets go through the same rules as the framework's own: the
 * replay gives them its own entity IDs, UUIDs, team names and map IDs. Allowed
 * are entities (in a world or a scene), scoreboard packets and plugin channel
 * messages, chat and titles (for a recording), boss bars, player profiles,
 * particles, sounds and level events. Packets a viewer's client depends on, and
 * blocks, are refused.</p>
 *
 * @since 1.0
 */
public interface ContributionService {

    /**
     * Registers a key. It is released when the plugin is disabled, and its
     * contributions are closed.
     *
     * @param owner the plugin
     * @param key the key
     * @throws IllegalArgumentException when another enabled plugin holds the key
     * @since 1.0
     */
    void register(Plugin owner, PacketKey key);

    /**
     * Registers a data type. It is released when the plugin is disabled.
     *
     * @param owner the plugin
     * @param type the type
     * @throws IllegalArgumentException when another enabled plugin holds the key
     * @since 1.0
     */
    void register(Plugin owner, DataType<?> type);

    /**
     * Starts recording a plugin's own data.
     *
     * @param type a registered type
     * @param scope one recording; data has no place of its own
     * @param state the values that hold the whole state as it is now, read on
     *              the server thread
     * @param <T> the value
     * @return the contribution
     * @throws IllegalArgumentException when the type is not registered or the
     *         scope is not a recording
     * @throws dev.voldechse.replayframework.api.replay.ReplayStateException
     *         when the recording is not running
     * @since 1.0
     */
    <T> DataContribution<T> data(DataType<T> type, ContributionScope scope, Supplier<List<T>> state);

    /**
     * Listens to a type in every playback from now on. The registration ends
     * when the plugin is disabled.
     *
     * @param owner the plugin
     * @param type the type
     * @param listener gets the values
     * @param <T> the value
     * @throws IllegalArgumentException when the type already has a listener
     * @since 1.0
     */
    <T> void listen(Plugin owner, DataType<T> type, DataListener<T> listener);

    /**
     * Starts a packet contribution.
     *
     * @param key a registered key
     * @param scope where it goes
     * @param value its content
     * @param replaces the values of the framework it takes over; only for a
     *                 recording or a world of one
     * @return the contribution
     * @throws IllegalArgumentException when the key is not registered, or a
     *         scene contribution would replace a value
     * @throws dev.voldechse.replayframework.api.replay.ReplayStateException
     *         when the recording is not running
     * @since 1.0
     */
    PacketContribution packets(
            PacketKey key, ContributionScope scope, PacketValue value, FrameworkValue... replaces);
}
