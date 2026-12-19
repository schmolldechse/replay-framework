package dev.voldechse.replayframework.studio.menu;

import dev.voldechse.replayframework.api.replay.ReplaySummary;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.gui.ButtonStyle;
import dev.voldechse.replayframework.studio.gui.Canvas;
import dev.voldechse.replayframework.studio.gui.Controls;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import dev.voldechse.replayframework.studio.gui.Screen;
import dev.voldechse.replayframework.studio.gui.element.Block;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.entity.Player;

import static dev.voldechse.replayframework.studio.menu.MenuText.BAD;
import static dev.voldechse.replayframework.studio.menu.MenuText.INK;
import static dev.voldechse.replayframework.studio.menu.MenuText.MUTED;
import static dev.voldechse.replayframework.studio.menu.MenuText.key;

/** Asks before a replay is deleted for good. */
final class ReplayDeleteScreen implements Screen<Boolean> {

    private final ReplayMenus menus;
    private final ReplaySummary summary;
    private final Consumer<Navigation> refreshList;

    ReplayDeleteScreen(ReplayMenus menus, ReplaySummary summary, Consumer<Navigation> refreshList) {
        this.menus = menus;
        this.summary = summary;
        this.refreshList = refreshList;
    }

    @Override
    public Boolean initialState(Player player) {
        return player.hasPermission(ReplayCommand.DELETE_PERMISSION);
    }

    @Override
    public ComponentLike title(Boolean state) {
        return key("replay-studio.gui.delete-window.title");
    }

    @Override
    public String layout(Boolean state) {
        return "delete";
    }

    @Override
    public ComponentLike closeLabel(Boolean state) {
        return key("replay-studio.gui.menu-close.button");
    }

    @Override
    public void render(Boolean state, Canvas canvas, Navigation.Actions<Boolean> actions) {
        canvas.region("head").add(
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.delete-heading.title").color(BAD)))),
                () -> List.of(Row.of(Row.Segment.of(Component.text(summary.title()).color(INK)))));
        canvas.region("body").add(
                Block.blank(),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.delete-explain.message").color(INK)))),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.delete-files.message").color(MUTED)))),
                Block.blank(),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.delete-final.message").color(MUTED)))));
    }

    @Override
    public void controls(Boolean state, Controls controls, Navigation.Actions<Boolean> actions) {
        if (state) {
            controls.button(key("replay-studio.gui.delete-confirm.button"), ButtonStyle.DANGER, (click, entered) -> {
                if (!click.player().hasPermission(ReplayCommand.DELETE_PERMISSION)) {
                    click.back();
                    return;
                }
                click.defer(menus.replays().delete(summary.replayId()), (done, failure) -> {
                    if (failure != null) {
                        menus.fail(done.player(), "replay-studio.gui.delete-failed.error", failure);
                        done.back();
                        return;
                    }
                    done.back();
                    done.back();
                    refreshList.accept(done);
                    done.player().sendMessage(Component.translatable("replay-studio.gui.delete-done.message",
                            Argument.string("title", summary.title())));
                });
            });
        }
        controls.button(key("replay-studio.gui.menu-cancel.button"), ButtonStyle.PLAIN, (click, entered) -> click.back());
    }
}
