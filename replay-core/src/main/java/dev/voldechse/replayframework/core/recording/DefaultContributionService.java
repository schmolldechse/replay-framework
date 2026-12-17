package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.Contributions;
import dev.voldechse.replayframework.adapter.SceneObservation;
import dev.voldechse.replayframework.api.contribution.ContributionScope;
import dev.voldechse.replayframework.api.contribution.ContributionService;
import dev.voldechse.replayframework.api.contribution.FrameworkValue;
import dev.voldechse.replayframework.api.contribution.PacketContribution;
import dev.voldechse.replayframework.api.contribution.PacketKey;
import dev.voldechse.replayframework.api.contribution.PacketValue;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import dev.voldechse.replayframework.core.ownership.Owned;
import dev.voldechse.replayframework.core.ownership.OwnedRegistry;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.Plugin;

/**
 * The contributions of plugins and the recordings they are in. A recording or
 * world contribution is in its one recording; a scene contribution is in every
 * recording, and each watch decides whether it covers the place.
 */
public final class DefaultContributionService implements ContributionService, Owned {

    private final Supplier<SceneObservation> observation;
    private final SceneWatches watches;
    private final OwnedRegistry<PacketKey> keys = new OwnedRegistry<>("contribution key");
    private final Map<Key, Plugin> owners = new LinkedHashMap<>();
    private final Set<Running> running = new LinkedHashSet<>();
    private final Map<RecordingSessionId, DefaultRecordingSession> recordings = new LinkedHashMap<>();

    DefaultContributionService(Supplier<SceneObservation> observation, SceneWatches watches) {
        this.observation = Objects.requireNonNull(observation, "observation");
        this.watches = Objects.requireNonNull(watches, "watches");
    }

    @Override
    public synchronized void register(Plugin owner, PacketKey key) {
        Objects.requireNonNull(key, "key");
        keys.register(owner, key.key(), key);
        owners.put(key.key(), owner);
    }

    @Override
    public synchronized PacketContribution packets(
            PacketKey key, ContributionScope scope, PacketValue value, FrameworkValue... replaces) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(value, "value");
        Plugin owner = keys.find(key.key())
                .map(found -> owners.get(key.key()))
                .orElseThrow(() -> new IllegalArgumentException(
                        "contribution key is not registered: " + key.key().asString()));
        Running contribution = new Running(key, owner, scope, value, Set.of(replaces));
        switch (scope) {
            case ContributionScope.Recording one -> contribution.attach(running(one.session()));
            case ContributionScope.World one -> contribution.attach(running(one.session()));
            case ContributionScope.Scene place -> {
                if (replaces.length > 0) {
                    throw new IllegalArgumentException("a scene contribution replaces nothing");
                }
                recordings.values().forEach(contribution::attach);
            }
        }
        running.add(contribution);
        return contribution;
    }

    private DefaultRecordingSession running(RecordingSession session) {
        DefaultRecordingSession known = recordings.get(session.id());
        if (known == null) {
            throw new ReplayStateException(session.replayId(), RecordingStatus.RECORDING);
        }
        return known;
    }

    /** A recording has its watch now: what concerns the whole scene joins it. */
    synchronized void opened(DefaultRecordingSession session) {
        recordings.put(session.id(), session);
        running.stream()
                .filter(contribution -> contribution.scope instanceof ContributionScope.Scene)
                .forEach(contribution -> contribution.attach(session));
    }

    /** A recording no longer takes packets. */
    synchronized void closed(RecordingSessionId sessionId) {
        recordings.remove(sessionId);
        running.forEach(contribution -> contribution.handles.remove(sessionId));
    }

    @Override
    public synchronized void retire(Plugin owner) {
        List.copyOf(running).stream()
                .filter(contribution -> contribution.owner == owner)
                .forEach(Running::close);
        keys.retire(owner);
    }

    @Override
    public synchronized void purge() {
        keys.purge();
        owners.keySet().removeIf(key -> keys.find(key).isEmpty());
    }

    private final class Running implements PacketContribution {
        private final PacketKey key;
        private final Plugin owner;
        private final ContributionScope scope;
        private final PacketValue value;
        private final Set<FrameworkValue> replaces;
        private final Map<RecordingSessionId, Contributions.Handle> handles = new LinkedHashMap<>();
        private boolean ended;

        private Running(PacketKey key, Plugin owner, ContributionScope scope, PacketValue value,
                Set<FrameworkValue> replaces) {
            this.key = key;
            this.owner = owner;
            this.scope = scope;
            this.value = value;
            this.replaces = replaces;
        }

        private void attach(DefaultRecordingSession session) {
            ReplayManifest.Contribution.Scope kind = switch (scope) {
                case ContributionScope.Recording ignored -> ReplayManifest.Contribution.Scope.RECORDING;
                case ContributionScope.World ignored -> ReplayManifest.Contribution.Scope.WORLD;
                case ContributionScope.Scene ignored -> ReplayManifest.Contribution.Scope.SCENE;
            };
            int source = session.contributed(key.key().asString(), owner.getName(),
                    ReplayManifest.Contribution.Kind.PACKETS, 0, kind);
            Contributions.Spec spec = switch (scope) {
                case ContributionScope.Recording ignored -> spec(source, Optional.empty());
                case ContributionScope.World one -> spec(source, Optional.of(one.world()));
                case ContributionScope.Scene place -> new Contributions.Spec(
                        source, Optional.of(place.world()), Optional.of(place.position()), replaces,
                        value::state, value::clear);
            };
            watches.contribute(session.id(), spec)
                    .ifPresent(handle -> handles.put(session.id(), handle));
        }

        private Contributions.Spec spec(int source, Optional<Key> world) {
            return new Contributions.Spec(
                    source, world, Optional.empty(), replaces, value::state, value::clear);
        }

        @Override
        public void send(Object packet) {
            Objects.requireNonNull(packet, "packet");
            observation.get()
                    .refusal(packet, scope instanceof ContributionScope.Recording)
                    .ifPresent(reason -> {
                        throw new IllegalArgumentException(reason);
                    });
            List<Contributions.Handle> current;
            synchronized (DefaultContributionService.this) {
                current = new ArrayList<>(handles.values());
            }
            current.forEach(handle -> handle.send(packet));
        }

        @Override
        public void close() {
            synchronized (DefaultContributionService.this) {
                if (ended) {
                    return;
                }
                ended = true;
                handles.values().forEach(Contributions.Handle::close);
                handles.clear();
                running.remove(this);
            }
        }
    }
}
