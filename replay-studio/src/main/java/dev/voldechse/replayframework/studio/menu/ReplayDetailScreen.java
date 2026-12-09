package dev.voldechse.replayframework.studio.menu;

import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplaySummary;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.gui.ButtonStyle;
import dev.voldechse.replayframework.studio.gui.Canvas;
import dev.voldechse.replayframework.studio.gui.Controls;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import dev.voldechse.replayframework.studio.gui.Screen;
import dev.voldechse.replayframework.studio.gui.element.Block;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.entity.Player;

import static dev.voldechse.replayframework.studio.menu.MenuText.ACCENT;
import static dev.voldechse.replayframework.studio.menu.MenuText.BAD;
import static dev.voldechse.replayframework.studio.menu.MenuText.INK;
import static dev.voldechse.replayframework.studio.menu.MenuText.MUTED;
import static dev.voldechse.replayframework.studio.menu.MenuText.key;

/** What the catalog knows of one replay, with what the player may do with it. */
final class ReplayDetailScreen implements Screen<ReplayDetailScreen.State> {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** What the viewer may do; the summary does not change while the screen is open. */
    record State(boolean play, boolean delete, boolean inspect) {
    }

    private final ReplayMenus menus;
    private final ReplaySummary summary;
    private final Consumer<Navigation> refreshList;

    ReplayDetailScreen(ReplayMenus menus, ReplaySummary summary, Consumer<Navigation> refreshList) {
        this.menus = menus;
        this.summary = summary;
        this.refreshList = refreshList;
    }

    @Override
    public State initialState(Player player) {
        return new State(player.hasPermission(ReplayCommand.PLAY_PERMISSION),
                player.hasPermission(ReplayCommand.DELETE_PERMISSION),
                player.hasPermission(ReplayCommand.INSPECT_PERMISSION));
    }

    @Override
    public ComponentLike title(State state) {
        return key("replay-studio.gui.detail-window.title");
    }

    @Override
    public String layout(State state) {
        return "detail";
    }

    @Override
    public ComponentLike closeLabel(State state) {
        return key("replay-studio.gui.menu-close.button");
    }

    private boolean playable() {
        return summary.status() == RecordingStatus.AVAILABLE && summary.compatibility().playable();
    }

    @Override
    public void render(State state, Canvas canvas, Navigation.Actions<State> actions) {
        canvas.region("head").add(
                () -> List.of(Row.of(Row.Segment.of(Component.text(summary.title()).color(INK)))),
                () -> List.of(Row.of(Row.Segment.of(Component.text(summary.replayId().value().toString()
                        .substring(0, 8)).color(MUTED)))));
        Component status = switch (summary.status()) {
            case AVAILABLE -> playable() ? key("replay-studio.gui.detail-playable.message").color(ACCENT)
                    : key("replay-studio.gui.row-unplayable.message").color(BAD);
            case FAILED -> key("replay-studio.gui.row-failed.message").color(BAD);
            default -> MenuText.progress(summary.status());
        };
        Canvas.Area facts = canvas.region("facts");
        fact(facts, "replay-studio.gui.detail-duration.item", Component.text(MenuText.duration(summary.duration())).color(INK));
        fact(facts, "replay-studio.gui.detail-created.item", Component.text(DATE.format(summary.createdAt().atZone(ZoneId.systemDefault())))
                .color(INK));
        fact(facts, "replay-studio.gui.detail-size.item", Component.text(MenuText.size(summary.totalBytes())).color(INK));
        fact(facts, "replay-studio.gui.detail-adapter.item", Component.text(summary.adapterId()).color(INK));
        fact(facts, "replay-studio.gui.detail-status.item", status);
        if (state.inspect()) {
            Row box = Row.blank().withSprite("admin_box", 0);
            canvas.region("admin").add(Block.of(box,
                    line("replay-studio.gui.detail-id.item", Component.text(summary.replayId().value().toString()).color(INK)),
                    line("replay-studio.gui.detail-compatibility.item", Component.text(summary.compatibility().describe()).color(INK)),
                    line("replay-studio.gui.detail-bytes.item", Component.text(summary.totalBytes() + " B").color(INK))));
        }
    }

    private static void fact(Canvas.Area area, String name, Component value) {
        area.add(Block.of(line(name, value), Row.blank()));
    }

    private static Row line(String label, Component value) {
        return new Row(List.of(Row.Segment.of(key(label).color(MUTED)).width(92), Row.Segment.of(value)), 0, List.of());
    }

    @Override
    public void controls(State state, Controls controls, Navigation.Actions<State> actions) {
        if (state.play() && playable()) {
            controls.button(key("replay-studio.gui.menu-play.button"), ButtonStyle.PRIMARY, (click, entered) -> {
                click.close();
                menus.play(click.player(), summary.replayId());
            });
        }
        boolean deletable = summary.status() == RecordingStatus.AVAILABLE || summary.status() == RecordingStatus.FAILED;
        if (state.delete() && deletable) {
            controls.button(key("replay-studio.gui.menu-delete.button"), ButtonStyle.DANGER,
                    (click, entered) -> click.open(new ReplayDeleteScreen(menus, summary, refreshList)));
        }
        controls.button(key("replay-studio.gui.menu-back.button"), ButtonStyle.PLAIN, (click, entered) -> click.back());
    }
}
