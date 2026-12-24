package dev.voldechse.replayframework.studio.ui.subject;

import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.Optional;
import net.kyori.adventure.key.Key;

/** The views of the subjects a replay can show, and the choice between them. */
public final class SubjectViews {
    private static final SubjectView PLAYER = new PlayerView();
    private static final SubjectView MOB = new MobView();

    private SubjectViews() {
    }

    /** The view of a container block, such as a chest or a furnace. */
    public static SubjectView container(Key block) {
        return new ContainerView(block);
    }

    /** The view of a player or another entity, by what was recorded of it. */
    public static SubjectView entity(Optional<SubjectState> state) {
        return isPlayer(state) ? PLAYER : MOB;
    }

    /** A player has a hotbar and an inventory. */
    static boolean isPlayer(Optional<SubjectState> state) {
        return state.isPresent()
                && state.get().aspect(SubjectState.HOTBAR).isPresent()
                && state.get().aspect(SubjectState.INVENTORY).isPresent();
    }
}
