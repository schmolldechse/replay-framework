package dev.voldechse.replayframework.api.marker;

import java.util.List;
import org.bukkit.plugin.Plugin;

/**
 * The marker kinds the editor knows.
 *
 * <p>Marking a recording does not need a registration. A registered kind is what
 * lets the editor build a form for the data of its markers.</p>
 *
 * @since 1.0
 */
public interface MarkerService {
    /**
     * Makes a kind known to the editor until the plugin is disabled.
     *
     * @param owner the plugin the kind belongs to
     * @param key the kind
     * @throws IllegalArgumentException when another key has this name
     * @throws IllegalStateException when the plugin is not enabled
     */
    void register(Plugin owner, MarkerKey<?> key);

    /** {@return the registered kinds, ordered by their name} */
    List<MarkerKey<?>> keys();
}
