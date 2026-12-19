package dev.voldechse.replayframework.core.ownership;

import org.bukkit.plugin.Plugin;

/**
 * Something that holds objects of other plugins and gives them up when their
 * owner is disabled.
 *
 * <p>Release has two steps because a plugin is told about its disabling before
 * it cleans up: what it registered stays usable until {@link #purge()}, which
 * the runtime calls once the owner has finished disabling.</p>
 */
public interface Owned {
    /**
     * Marks everything of the owner for release. Its names become free for a
     * new registration at once.
     *
     * @param owner the plugin that is being disabled
     */
    void retire(Plugin owner);

    /** Drops everything marked by {@link #retire(Plugin)}. */
    void purge();

    /**
     * @param owner the plugin that wants to register something
     * @return the owner
     * @throws IllegalStateException when the plugin is not enabled
     */
    static Plugin requireEnabled(Plugin owner) {
        java.util.Objects.requireNonNull(owner, "owner");
        if (!owner.isEnabled()) {
            throw new IllegalStateException("plugin is not enabled: " + owner.getName());
        }
        return owner;
    }
}
