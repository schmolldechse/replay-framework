package dev.voldechse.replayframework.adapter.playback.viewer;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntFunction;

/**
 * What the viewer's scene showed at one {@link ShownPosition}: a consistent
 * copy, so the position, the world and the entities belong together however
 * the playback moves on.
 *
 * @param position how far the viewer was served
 * @param world the recorded world the viewer watches, when one was chosen
 * @param entities every entity of that world
 * @param entityByClientId the entity the viewer's client knows by an ID
 */
public record ShownScene(
        ShownPosition position,
        Optional<String> world,
        List<RecordedEntity> entities,
        IntFunction<Optional<RecordedEntity>> entityByClientId) {

    /** Validates the parts. */
    public ShownScene {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(world, "world");
        entities = List.copyOf(entities);
        Objects.requireNonNull(entityByClientId, "entityByClientId");
    }

    /** What the scene shows of the entity the viewer's client knows by this ID. */
    public Optional<RecordedEntity> entity(int clientEntityId) {
        return entityByClientId.apply(clientEntityId);
    }
}
