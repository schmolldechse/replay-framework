package dev.voldechse.replayframework.api.recording;

import java.util.Objects;
import java.util.UUID;

/**
 * The scoreboard a recording takes its teams and the objective below the names
 * from. Only teams with a member in the recorded scene are recorded, with
 * those members.
 *
 * @since 1.0
 */
public sealed interface ScoreboardSource {

    /**
     * The server's main scoreboard.
     *
     * @return the main scoreboard
     * @since 1.0
     */
    static ScoreboardSource mainBoard() {
        return new MainBoard();
    }

    /**
     * The board a player sees, for servers that give every player a board of
     * their own. While the player is offline there are no teams to record.
     *
     * @param player the player's UUID
     * @return the player's scoreboard
     * @since 1.0
     */
    static ScoreboardSource ofPlayer(UUID player) {
        return new PlayerBoard(player);
    }

    /**
     * The main scoreboard.
     *
     * @since 1.0
     */
    record MainBoard() implements ScoreboardSource {
    }

    /**
     * The scoreboard of a player.
     *
     * @param player the player's UUID
     * @since 1.0
     */
    record PlayerBoard(UUID player) implements ScoreboardSource {
        /** Requires a player. */
        public PlayerBoard {
            Objects.requireNonNull(player, "player");
        }
    }
}
