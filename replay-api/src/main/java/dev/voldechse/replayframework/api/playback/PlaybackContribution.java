package dev.voldechse.replayframework.api.playback;

import java.util.Optional;
import net.kyori.adventure.key.Key;

/**
 * What a plugin added to the replay of a playback.
 *
 * @param key the plugin's key
 * @param plugin the name of the plugin
 * @param data whether it is the plugin's own data rather than packets
 * @param skipped why the data is not played: nothing listens to it, or it was
 *                written by a newer version; empty when it is played
 * @since 1.0
 */
public record PlaybackContribution(Key key, String plugin, boolean data, Optional<String> skipped) {
}
