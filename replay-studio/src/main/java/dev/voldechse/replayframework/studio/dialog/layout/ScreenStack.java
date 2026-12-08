package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.ArrayDeque;
import java.util.Deque;
import net.kyori.adventure.text.ComponentLike;
import org.bukkit.entity.Player;

/** The screens one player went through, the current one on top. */
final class ScreenStack {

    /** A screen with this player's state of it. */
    static final class Frame<S> {
        private final Screen<S> screen;
        private S state;

        private Frame(Screen<S> screen, S state) {
            this.screen = screen;
            this.state = state;
        }

        ComponentLike title() {
            return screen.title(state);
        }

        ComponentLike closeLabel() {
            return screen.closeLabel(state);
        }

        void draw(Canvas canvas) {
            screen.render(state, canvas, change -> click -> state = change.apply(state));
        }
    }

    private final Deque<Frame<?>> frames = new ArrayDeque<>();

    <S> void push(Screen<S> screen, Player player) {
        frames.push(new Frame<>(screen, screen.initialState(player)));
    }

    /** @return whether a screen is left */
    boolean pop() {
        frames.poll();
        return !frames.isEmpty();
    }

    Frame<?> current() {
        return frames.element();
    }
}
