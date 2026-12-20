package dev.voldechse.replayframework.core.tracks;

import dev.voldechse.replayframework.adapter.BarrierCheckpointRequest;
import dev.voldechse.replayframework.adapter.CheckpointTask;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackTypeId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The built-in track types by stable identifier. Runtime code looks up the
 * implementation of a specification or key here instead of switching over a
 * closed enum across modules.
 */
public final class TrackTypeRegistry {

    private static final TrackTypeRegistry BUILT_INS = new TrackTypeRegistry(List.of(
            new GlobalTrackType(),
            new WorldTrackType(),
            new SubjectStateTrackType(),
            new BlockStateTrackType()));

    private final Map<TrackTypeId, TrackType<?>> byId = new LinkedHashMap<>();

    private TrackTypeRegistry(List<TrackType<?>> types) {
        for (TrackType<?> type : types) {
            if (byId.put(type.id(), type) != null) {
                throw new IllegalArgumentException("duplicate track type: " + type.id());
            }
        }
    }

    /** Returns the registry of the framework's built-in track types. */
    public static TrackTypeRegistry builtIns() {
        return BUILT_INS;
    }

    /** The implementation of the type with this identifier, when it is known. */
    public Optional<TrackType<?>> find(TrackTypeId id) {
        return Optional.ofNullable(byId.get(Objects.requireNonNull(id, "id")));
    }

    /** The implementation for a specification; unknown types are a programming error here. */
    public TrackType<?> typeOf(TrackSpec spec) {
        Objects.requireNonNull(spec, "spec");
        TrackType<?> type = byId.get(spec.type());
        if (type == null) {
            throw new IllegalArgumentException("unknown track type: " + spec.type());
        }
        if (!type.specType().isInstance(spec)) {
            throw new IllegalArgumentException(
                    "track " + spec.key() + " is not handled by " + spec.type());
        }
        return type;
    }

    /** The display name of a track through its type implementation. */
    public String displayName(TrackSpec spec) {
        return displayNameUnchecked(spec);
    }

    @SuppressWarnings("unchecked")
    private <S extends TrackSpec> String displayNameUnchecked(S spec) {
        TrackType<S> type = (TrackType<S>) typeOf(spec);
        return type.displayName(spec);
    }

    /** Builds the checkpoint request of the given track keys at one barrier. */
    public BarrierCheckpointRequest checkpointRequest(
            List<TrackKey> keys, TrackType.CheckpointInputs inputs) {
        List<CheckpointTask> tasks = keys.stream()
                .map(key -> checkpointTask(key, inputs))
                .flatMap(Optional::stream)
                .toList();
        return new BarrierCheckpointRequest(tasks);
    }

    /** Builds the checkpoint request of the given existing track specifications. */
    public BarrierCheckpointRequest checkpointRequestForTracks(
            List<? extends TrackSpec> tracks, TrackType.CheckpointInputs inputs) {
        List<CheckpointTask> tasks = tracks.stream()
                .map(track -> checkpointTask(track, inputs))
                .flatMap(Optional::stream)
                .toList();
        return new BarrierCheckpointRequest(tasks);
    }

    /** The checkpoint contribution of one existing track specification. */
    public Optional<CheckpointTask> checkpointTask(TrackSpec spec, TrackType.CheckpointInputs inputs) {
        TrackType<?> type = typeOf(spec);
        return type.checkpointTask(spec.key(), inputs);
    }

    private Optional<CheckpointTask> checkpointTask(TrackKey key, TrackType.CheckpointInputs inputs) {
        TrackType<?> type = byId.get(key.type());
        if (type == null) {
            throw new IllegalArgumentException("unknown track type: " + key.type());
        }
        return type.checkpointTask(key, inputs);
    }
}
