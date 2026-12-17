package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.api.contribution.DataContribution;
import dev.voldechse.replayframework.api.contribution.DataListener;
import dev.voldechse.replayframework.api.contribution.DataType;
import dev.voldechse.replayframework.core.playback.PlaybackContributions;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.Executor;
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
public final class DefaultContributionService implements ContributionService, PlaybackContributions, Owned {

    private final Supplier<SceneObservation> observation;
    private final SceneWatches watches;
    private final OwnedRegistry<PacketKey> keys = new OwnedRegistry<>("contribution key");
    private final Map<Key, Plugin> owners = new LinkedHashMap<>();
    private final Set<Running> running = new LinkedHashSet<>();
    private final OwnedRegistry<DataType<?>> types = new OwnedRegistry<>("data type");
    private final OwnedRegistry<Listening<?>> listeners = new OwnedRegistry<>("data listener");
    private final Map<Key, Plugin> typeOwners = new LinkedHashMap<>();
    private volatile Executor serverThread = Runnable::run;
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

    /** Where listeners are called; set by the runtime that has a server thread. */
    public void serverThread(Executor executor) {
        this.serverThread = Objects.requireNonNull(executor, "executor");
    }

    @Override
    public Executor serverThread() {
        return serverThread;
    }

    @Override
    public Optional<Listening<?>> listening(Key type) {
        return listeners.find(type);
    }

    @Override
    public boolean contributable(Object packet) {
        return observation.get().refusal(packet, true).isEmpty()
                || observation.get().refusal(packet, false).isEmpty();
    }

    @Override
    public synchronized void register(Plugin owner, DataType<?> type) {
        Objects.requireNonNull(type, "type");
        types.register(owner, type.key(), type);
        typeOwners.put(type.key(), owner);
    }

    @Override
    public synchronized <T> void listen(Plugin owner, DataType<T> type, DataListener<T> listener) {
        Objects.requireNonNull(type, "type");
        listeners.register(owner, type.key(), new Listening<>(type, Objects.requireNonNull(listener, "listener")));
    }

    @Override
    public synchronized <T> DataContribution<T> data(
            DataType<T> type, ContributionScope scope, Supplier<List<T>> state) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(state, "state");
        if (!(scope instanceof ContributionScope.Recording one)) {
            throw new IllegalArgumentException("data belongs to one recording");
        }
        if (types.find(type.key()).filter(type::equals).isEmpty()) {
            throw new IllegalArgumentException("data type is not registered: " + type.key().asString());
        }
        DefaultRecordingSession session = running(one.session());
        int source = session.contributed(type.key().asString(), typeOwners.get(type.key()).getName(),
                ReplayManifest.Contribution.Kind.DATA, type.version(),
                ReplayManifest.Contribution.Scope.RECORDING);
        Running contribution = new Running(null, typeOwners.get(type.key()), scope, new PacketValue() {
            @Override
            public List<?> state() {
                return List.of(new Contributions.Data(true, encodeState(type, state.get())));
            }

            @Override
            public List<?> clear() {
                return List.of();
            }
        }, Set.of());
        watches.contribute(session.id(), contribution.spec(source, Optional.empty()))
                .ifPresent(handle -> contribution.handles.put(session.id(), handle));
        running.add(contribution);
        return new DataContribution<T>() {
            @Override
            public void send(T value) {
                Contributions.Data data = new Contributions.Data(false, encode(type, value));
                List<Contributions.Handle> current;
                synchronized (DefaultContributionService.this) {
                    current = new ArrayList<>(contribution.handles.values());
                }
                current.forEach(handle -> handle.send(data));
            }

            @Override
            public void close() {
                contribution.close();
            }
        };
    }

    private static <T> byte[] encode(DataType<T> type, T value) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            type.codec().write(Objects.requireNonNull(value, "value"), output);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return bytes.toByteArray();
    }

    /** The number of values and then each with its length. */
    private static <T> byte[] encodeState(DataType<T> type, List<T> values) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(values.size());
            for (T value : values) {
                byte[] encoded = encode(type, value);
                output.writeInt(encoded.length);
                output.write(encoded);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return bytes.toByteArray();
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
        types.retire(owner);
        listeners.retire(owner);
    }

    @Override
    public synchronized void purge() {
        keys.purge();
        types.purge();
        listeners.purge();
        typeOwners.keySet().removeIf(key -> types.find(key).isEmpty());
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
