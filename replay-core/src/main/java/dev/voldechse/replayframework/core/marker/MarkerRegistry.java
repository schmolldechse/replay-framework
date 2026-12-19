package dev.voldechse.replayframework.core.marker;

import com.google.inject.Singleton;
import dev.voldechse.replayframework.api.marker.MarkerKey;
import dev.voldechse.replayframework.api.marker.MarkerService;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.core.ownership.Owned;
import dev.voldechse.replayframework.core.ownership.OwnedRegistry;
import java.util.List;
import java.util.Objects;
import org.bukkit.plugin.Plugin;

/** The marker kinds the editor knows. */
@Singleton
public final class MarkerRegistry implements MarkerService, Owned {
    private final OwnedRegistry<MarkerKey<?>> kinds = new OwnedRegistry<>("marker key");

    /** Creates the registry with the kinds of the framework. */
    public MarkerRegistry() {
        kinds.builtIn(ReplayMarkers.PLAIN.key(), ReplayMarkers.PLAIN);
    }

    @Override
    public void register(Plugin owner, MarkerKey<?> key) {
        Objects.requireNonNull(key, "key");
        kinds.register(owner, key.key(), key);
    }

    @Override
    public List<MarkerKey<?>> keys() {
        return kinds.values();
    }

    @Override
    public void retire(Plugin owner) {
        kinds.retire(owner);
    }

    @Override
    public void purge() {
        kinds.purge();
    }
}
