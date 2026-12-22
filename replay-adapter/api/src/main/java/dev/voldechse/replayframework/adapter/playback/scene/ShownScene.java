package dev.voldechse.replayframework.adapter.playback.scene;

import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntFunction;

/**
 * What the viewer's scene showed at one {@link ShownPosition}: a consistent
 * copy, so the position, the world, the entities and the players belong
 * together however the playback moves on.
 *
 * @param position how far the viewer was served
 * @param world the recorded world the viewer watches, when one was chosen
 * @param entities every entity of that world
 * @param players every known player, with its location when it is in the scene
 * @param entityByClientId the entity the viewer's client knows by an ID
 */
public record ShownScene(
        ShownPosition position,
        Optional<String> world,
        List<RecordedEntity> entities,
        List<RecordedPlayer> players,
        IntFunction<Optional<RecordedEntity>> entityByClientId) {

    /** Nothing was shown yet. */
    public static final ShownScene EMPTY =
            new ShownScene(ShownPosition.START, Optional.empty(), List.of(), List.of(), id -> Optional.empty());

    /** Validates the parts. */
    public ShownScene {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(world, "world");
        entities = List.copyOf(entities);
        players = List.copyOf(players);
        Objects.requireNonNull(entityByClientId, "entityByClientId");
    }

    /** What the scene shows of the entity the viewer's client knows by this ID. */
    public Optional<RecordedEntity> entity(int clientEntityId) {
        return entityByClientId.apply(clientEntityId);
    }
}
