package dev.voldechse.replayframework.api.contribution;

/**
 * A value of the framework that a contribution can take over for a recording.
 * While it is taken over, the framework records nothing of it, so that there
 * are never two sources.
 *
 * @since 1.0
 */
public enum FrameworkValue {
    /** Teams and the objective below the names. */
    SCOREBOARD,
    /** Boss bars. */
    BOSS_BARS,
    /** The player list with the profiles; replayed players need them. */
    PLAYER_LIST
}
