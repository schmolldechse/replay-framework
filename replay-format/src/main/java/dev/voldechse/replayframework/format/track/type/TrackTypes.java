package dev.voldechse.replayframework.format.track.type;

import dev.voldechse.replayframework.format.track.TrackType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The track types a reader knows. A type is found by the identifier the manifest names. */
public final class TrackTypes {

    /** The track types of this framework. A new type is added here and nowhere else in the format. */
    public static final TrackTypes BUILT_IN = new TrackTypes(List.of(
            GlobalTrack.TYPE, TerrainTrack.TYPE, WorldTrack.TYPE, SubjectTrack.TYPE, ContainerTrack.TYPE));

    private final Map<String, TrackType<?>> byId = new LinkedHashMap<>();

    /**
     * @param types the known types
     * @throws IllegalArgumentException when two share an identifier
     */
    public TrackTypes(List<TrackType<?>> types) {
        for (TrackType<?> type : Objects.requireNonNull(types, "types")) {
            if (byId.putIfAbsent(type.id(), type) != null) {
                throw new IllegalArgumentException("duplicate track type: " + type);
            }
        }
    }

    /** These types and one more. */
    public TrackTypes with(TrackType<?> type) {
        List<TrackType<?>> types = new ArrayList<>(byId.values());
        types.add(Objects.requireNonNull(type, "type"));
        return new TrackTypes(types);
    }

    /** The type with the given identifier, when it is known. */
    public Optional<TrackType<?>> find(String id) {
        return Optional.ofNullable(byId.get(id));
    }

    /** The features the known types belong to. */
    public Set<String> features() {
        Set<String> features = new LinkedHashSet<>();
        byId.values().forEach(type -> type.feature().ifPresent(features::add));
        return features;
    }
}
