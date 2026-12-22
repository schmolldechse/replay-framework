package dev.voldechse.replayframework.studio.menu;

import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.api.replay.ReplaySummary;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.gui.ButtonStyle;
import dev.voldechse.replayframework.studio.gui.Canvas;
import dev.voldechse.replayframework.studio.gui.Controls;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import dev.voldechse.replayframework.studio.gui.Screen;
import dev.voldechse.replayframework.studio.gui.element.Block;
import dev.voldechse.replayframework.studio.gui.element.Heading;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.entity.Player;

import static dev.voldechse.replayframework.studio.menu.MenuText.ACCENT;
import static dev.voldechse.replayframework.studio.menu.MenuText.BAD;
import static dev.voldechse.replayframework.studio.menu.MenuText.INK;
import static dev.voldechse.replayframework.studio.menu.MenuText.MUTED;
import static dev.voldechse.replayframework.studio.menu.MenuText.key;
import static dev.voldechse.replayframework.studio.menu.MenuText.muted;

/** What the catalog knows of one replay, with what the player may do with it. */
final class ReplayDetailScreen implements Screen<ReplayDetailScreen.State> {

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm");

    /** Distance between the texts of two cards, which is the distance of their boxes. */
    private static final int CARD = 86;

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
        return state.inspect() ? "detail_staff" : "detail";
    }

    @Override
    public ComponentLike closeLabel(State state) {
        return key("replay-studio.gui.menu-close.button");
    }

    private boolean playable() {
        return summary.status() == RecordingStatus.AVAILABLE && summary.compatibility().playable();
    }

    /**
     * A replay whose deletion did not finish can be deleted again. One in a store this server
     * does not have or cannot reach now cannot be deleted from here.
     */
    private boolean deletable() {
        return switch (summary.status()) {
            case AVAILABLE, FAILED, DELETING ->
                    !(summary.compatibility() instanceof ReplayCompatibility.StoreMissing
                            || summary.compatibility() instanceof ReplayCompatibility.StoreUnreachable);
            case INITIALIZING, RECORDING, FINALIZING -> false;
        };
    }

    @Override
    public void render(State state, Canvas canvas, Navigation.Actions<State> actions) {
        // A click on the corner of the head copies the whole ID.
        Row.Segment copy = Row.Segment.of(Component.empty()).width(26)
                .tooltip(key("replay-studio.gui.detail-copy.hover")).copying(summary.replayId().value().toString());
        canvas.region("head").add(
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.detail-heading.title").color(INK)
                        .decorate(TextDecoration.BOLD)), copy)),
                () -> List.of(Row.of(Row.Segment.of(Component.text(summary.replayId().value().toString()
                        .substring(0, 8)).color(MUTED)), copy)));
        // Three cards, the last one wider for the date.
        canvas.region("cards").add(Block.of(
                cards(key("replay-studio.gui.detail-duration.item").color(MUTED),
                        key("replay-studio.gui.detail-size.item").color(MUTED),
                        key("replay-studio.gui.detail-created.item").color(MUTED)),
                cards(strong(MenuText.duration(summary.duration())),
                        strong(MenuText.size(summary.totalBytes())),
                        strong(SHORT_DATE.format(summary.createdAt().atZone(ZoneId.systemDefault()))))));
        String description = summary.description().strip();
        Component descriptionText = description.isEmpty()
                ? muted(key("replay-studio.gui.detail-no-description.message"))
                : Component.text(description).color(INK);
        Component status = switch (summary.status()) {
            case AVAILABLE -> playable() ? key("replay-studio.gui.detail-playable.message").color(ACCENT)
                    : key("replay-studio.gui.row-unplayable.message").color(BAD);
            case FAILED -> key("replay-studio.gui.row-failed.message").color(BAD);
            default -> MenuText.progress(summary.status());
        };
        // The status sits in a bar, red when the replay cannot be played, grey while it is in progress.
        Row statusRow = new Row(List.of(Row.Segment.of(key("replay-studio.gui.detail-status.item").color(MUTED)).width(86),
                Row.Segment.of(status).natural().pad(6), Row.Segment.of(Component.empty())), 0, List.of());
        String bar = playable() ? "tab"
                : summary.status() == RecordingStatus.AVAILABLE || summary.status() == RecordingStatus.FAILED ? "tabb" : "tabo";
        Row carrier = Row.blank().withBar(bar, statusRow, 1, 1, 0);
        canvas.region("facts").add(Block.of(
                line("replay-studio.gui.detail-title.item", Component.text(summary.title()).color(INK)),
                line("replay-studio.gui.detail-description.item", descriptionText),
                line("replay-studio.gui.detail-adapter.item", Component.text(summary.adapterId()).color(INK)),
                carrier, statusRow));
        if (state.inspect()) {
            // The ID is the one thing only the staff needs; the reason is only worth a line when it is not just "playable".
            boolean reason = !summary.compatibility().playable();
            Row box = Row.blank().withSprite(reason ? "admin_box_2" : "admin_box_1", 0);
            List<Row> rows = new ArrayList<>();
            rows.add(box);
            String id = summary.replayId().value().toString();
            rows.add(new Row(List.of(Row.Segment.of(key("replay-studio.gui.detail-id.item").color(MUTED)).width(24),
                    Row.Segment.of(Component.text(id).color(INK)).tooltip(key("replay-studio.gui.detail-copy.hover")).copying(id)),
                    0, List.of()));
            if (reason) {
                rows.add(line("replay-studio.gui.detail-compatibility.item",
                        Component.text(summary.compatibility().describe()).color(INK)));
            }
            canvas.region("admin").add(Heading.of(muted(key("replay-studio.gui.detail-technical-section.title"))),
                    Block.of(rows.toArray(Row[]::new)));
        }
    }

    private static Component strong(String text) {
        return Component.text(text).color(INK).decorate(TextDecoration.BOLD);
    }

    /** Three cards side by side, each with the width of its box in the panel. */
    private static Row cards(Component first, Component second, Component third) {
        return new Row(List.of(Row.Segment.of(first).width(CARD), Row.Segment.of(second).width(CARD),
                Row.Segment.of(third)), 8, List.of());
    }

    private static Row line(String label, Component value) {
        return new Row(List.of(Row.Segment.of(key(label).color(MUTED)).width(92), Row.Segment.of(value)), 0, List.of());
    }

    @Override
    public void controls(State state, Controls controls, Navigation.Actions<State> actions) {
        if (state.play() && playable()) {
            controls.button(key("replay-studio.gui.menu-play.button"), ButtonStyle.PRIMARY, "play", (click, entered) -> {
                click.close();
                menus.play(click.player(), summary.replayId());
            });
        }
        if (state.delete() && deletable()) {
            controls.button(key("replay-studio.gui.menu-delete.button"), ButtonStyle.DANGER, "trash",
                    (click, entered) -> click.open(new ReplayDeleteScreen(menus, summary, refreshList)));
        }
        controls.button(key("replay-studio.gui.menu-back.button"), ButtonStyle.PLAIN, "back", (click, entered) -> click.back());
    }
}
