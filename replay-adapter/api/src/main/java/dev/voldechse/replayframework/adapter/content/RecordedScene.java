package dev.voldechse.replayframework.adapter.content;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import java.util.List;

/**
 * Who and what was in one recorded world at a position.
 *
 * @param players every player the replay knows at the position, with its
 *                location when it is in this world
 * @param entities every entity of this world, players included
 */
public record RecordedScene(List<RecordedPlayer> players, List<RecordedEntity> entities) {

    /** Copies the lists. */
    public RecordedScene {
        players = List.copyOf(players);
        entities = List.copyOf(entities);
    }
}
