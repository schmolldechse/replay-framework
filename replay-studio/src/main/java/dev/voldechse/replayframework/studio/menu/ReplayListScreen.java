package dev.voldechse.replayframework.studio.menu;

import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplaySummary;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.gui.Canvas;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Row;
import dev.voldechse.replayframework.studio.gui.Screen;
import dev.voldechse.replayframework.studio.gui.element.Block;
import dev.voldechse.replayframework.studio.gui.element.Heading;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.BiFunction;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.entity.Player;

import static dev.voldechse.replayframework.studio.menu.MenuText.ACCENT;
import static dev.voldechse.replayframework.studio.menu.MenuText.BAD;
import static dev.voldechse.replayframework.studio.menu.MenuText.BRAND;
import static dev.voldechse.replayframework.studio.menu.MenuText.INK;
import static dev.voldechse.replayframework.studio.menu.MenuText.INK2;
import static dev.voldechse.replayframework.studio.menu.MenuText.MUTED;
import static dev.voldechse.replayframework.studio.menu.MenuText.key;
import static dev.voldechse.replayframework.studio.menu.MenuText.muted;

/** The catalog: filters on the left, sorting, seven replays and paging on the right. */
final class ReplayListScreen implements Screen<ReplayListScreen.State> {

    static final int PAGE_SIZE = 7;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm");

    enum Period {
        ALL("replay-studio.gui.filter-period-all.item", null),
        DAY("replay-studio.gui.filter-period-day.item", Duration.ofDays(1)),
        WEEK("replay-studio.gui.filter-period-week.item", Duration.ofDays(7)),
        MONTH("replay-studio.gui.filter-period-month.item", Duration.ofDays(30));

        final String key;
        final Duration within;

        Period(String key, Duration within) {
            this.key = key;
            this.within = within;
        }
    }

    enum Length {
        ALL("replay-studio.gui.filter-length-all.item", null, null),
        SHORT("replay-studio.gui.filter-length-short.item", null, Duration.ofMinutes(5)),
        MEDIUM("replay-studio.gui.filter-length-medium.item", Duration.ofMinutes(5), Duration.ofMinutes(30)),
        LONG("replay-studio.gui.filter-length-long.item", Duration.ofMinutes(30), null);

        final String key;
        final Duration atLeast;
        final Duration below;

        Length(String key, Duration atLeast, Duration below) {
            this.key = key;
            this.atLeast = atLeast;
            this.below = below;
        }
    }

    enum Availability {
        AVAILABLE("replay-studio.gui.filter-status-available.item", RecordingStatus.AVAILABLE),
        FAILED("replay-studio.gui.filter-status-failed.item", RecordingStatus.FAILED),
        ALL("replay-studio.gui.filter-status-all.item", null);

        final String key;
        final RecordingStatus status;

        Availability(String key, RecordingStatus status) {
            this.key = key;
            this.status = status;
        }
    }

    enum Sort {
        NEWEST("replay-studio.gui.sort-newest.item", ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.DESCENDING),
        OLDEST("replay-studio.gui.sort-oldest.item", ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.ASCENDING),
        LENGTH("replay-studio.gui.sort-length.item", ReplayQuery.SortField.DURATION, ReplayQuery.SortDirection.DESCENDING),
        TITLE("replay-studio.gui.sort-title.item", ReplayQuery.SortField.TITLE, ReplayQuery.SortDirection.ASCENDING);

        final String key;
        final ReplayQuery.SortField field;
        final ReplayQuery.SortDirection direction;

        Sort(String key, ReplayQuery.SortField field, ReplayQuery.SortDirection direction) {
            this.key = key;
            this.field = field;
            this.direction = direction;
        }
    }

    /** What the list shows; a change of a filter starts again at the first page. */
    record State(Period period, Length length, Availability availability, Sort sort, String text, int page,
            List<String> cursors, ReplayPage<ReplaySummary> result, boolean failed, boolean privileged,
            boolean canPlay) {

        State {
            cursors = List.copyOf(cursors);
        }

        static State initial(boolean privileged, boolean canPlay) {
            return new State(Period.ALL, Length.ALL, Availability.AVAILABLE, Sort.NEWEST, "", 0,
                    new ArrayList<>(List.of("")), null, false, privileged, canPlay);
        }

        State filtered(Period p, Length l, Availability a, Sort s, String t) {
            return new State(p, l, a, s, t, 0, new ArrayList<>(List.of("")), null, false,
                    privileged, canPlay);
        }

        State refreshed() {
            return new State(period, length, availability, sort, text, page, cursors, null, false, privileged, canPlay);
        }

        State atPage(int target) {
            return new State(period, length, availability, sort, text, target, cursors, null, false, privileged, canPlay);
        }

        State loaded(ReplayPage<ReplaySummary> page) {
            List<String> all = new ArrayList<>(cursors);
            if (page.hasNext() && all.size() == this.page + 1) {
                all.add(page.nextCursor().orElseThrow());
            }
            return new State(period, length, availability, sort, text, this.page, all, page, false, privileged, canPlay);
        }

        State failure() {
            return new State(period, length, availability, sort, text, page, cursors, null, true, privileged, canPlay);
        }

        long total() {
            return result == null ? 0 : result.totalCount().orElse(result.items().size());
        }

        int pages() {
            return (int) Math.max(1, (total() + PAGE_SIZE - 1) / PAGE_SIZE);
        }
    }

    private final ReplayMenus menus;

    ReplayListScreen(ReplayMenus menus) {
        this.menus = menus;
    }

    @Override
    public State initialState(Player player) {
        return State.initial(player.hasPermission(ReplayCommand.LIST_UNAVAILABLE_PERMISSION),
                player.hasPermission(ReplayCommand.PLAY_PERMISSION));
    }

    @Override
    public CompletionStage<State> load(State state) {
        if (state.result() != null || state.failed()) {
            return java.util.concurrent.CompletableFuture.completedFuture(state);
        }
        ReplayQuery.Builder query = ReplayQuery.builder()
                .orderBy(state.sort().field, state.sort().direction)
                .limit(PAGE_SIZE)
                .countTotal();
        RecordingStatus status = state.privileged() ? state.availability().status : RecordingStatus.AVAILABLE;
        if (status != null) {
            query.status(status);
        }
        if (state.period().within != null) {
            query.createdBetween(Instant.now().minus(state.period().within), Instant.now().plus(Duration.ofDays(1)));
        }
        if (state.length().atLeast != null) {
            query.durationAtLeast(state.length().atLeast);
        }
        if (state.length().below != null) {
            query.durationBelow(state.length().below);
        }
        if (!state.text().isBlank()) {
            query.textContains(state.text());
        }
        String cursor = state.cursors().get(state.page());
        if (!cursor.isEmpty()) {
            query.cursor(cursor);
        }
        return menus.replays().querySummaries(query.build())
                .<State>thenApply(state::loaded)
                .exceptionally(failure -> state.failure());
    }

    @Override
    public ComponentLike title(State state) {
        return key("replay-studio.gui.list-window.title");
    }

    @Override
    public String layout(State state) {
        return "list";
    }

    @Override
    public ComponentLike closeLabel(State state) {
        return key("replay-studio.gui.menu-close.button");
    }

    @Override
    public void render(State state, Canvas canvas, Navigation.Actions<State> actions) {
        Consumer<Navigation> refresh = actions.change(State::refreshed);
        canvas.region("brand").add(
                Block.blank(),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.list-area.subtitle").color(INK).font(BRAND)))));
        canvas.region("head").add(
                () -> List.of(Row.of(
                        Row.Segment.of(muted(key("replay-studio.gui.list-heading.title"))),
                        Row.Segment.of(Component.empty()).width(26).tooltip(key("replay-studio.gui.menu-refresh.hover")).onClick(refresh))),
                () -> List.of(Row.of(
                        Row.Segment.of(key("replay-studio.gui.list-count.subtitle", Argument.string("count", String.valueOf(state.total()))).color(INK).decorate(TextDecoration.BOLD)),
                        Row.Segment.of(Component.empty()).width(26).tooltip(key("replay-studio.gui.menu-refresh.hover")).onClick(refresh))));
        filters(state, canvas, actions);
        sort(state, canvas, actions);
        items(state, canvas, actions);
        pager(state, canvas, actions);
        Component search = state.text().isBlank() ? key("replay-studio.gui.search-hint.subtitle")
                : Component.text("„" + state.text() + "“");
        // the whole card opens the search, also the lines around its text and the tile
        Consumer<Navigation> open = openSearch(state, actions);
        Row.Segment edge = Row.Segment.of(Component.empty()).onClick(open);
        canvas.region("search").add(
                () -> List.of(Row.of(edge)),
                () -> List.of(Row.of(Row.Segment.of(key("replay-studio.gui.search-heading.title").color(INK)).onClick(open))
                        .indented(SEARCH_TEXT)),
                () -> List.of(Row.of(Row.Segment.of(search.color(MUTED)).onClick(open)).indented(SEARCH_TEXT)),
                () -> List.of(Row.of(edge)));
    }

    /** Units the text of the search card starts further right, for its tile. */
    private static final int SEARCH_TEXT = 30;

    private Consumer<Navigation> openSearch(State state, Navigation.Actions<State> actions) {
        return click -> click.open(new ReplaySearchScreen(state.text(),
                text -> actions.change(current -> current.filtered(current.period(), current.length(),
                        current.availability(), current.sort(), text))));
    }

    private void filters(State state, Canvas canvas, Navigation.Actions<State> actions) {
        Canvas.Area area = canvas.region("filters");
        group(area, "replay-studio.gui.filter-period-section.title", Period.values(), state.period(), p -> p.key,
                (p, s) -> s.filtered(p, s.length(), s.availability(), s.sort(), s.text()), actions);
        area.skip(1);
        group(area, "replay-studio.gui.filter-length-section.title", Length.values(), state.length(), l -> l.key,
                (l, s) -> s.filtered(s.period(), l, s.availability(), s.sort(), s.text()), actions);
        if (state.privileged()) {
            area.skip(1);
            group(area, "replay-studio.gui.filter-status-section.title", Availability.values(), state.availability(),
                    v -> v.key, (v, s) -> s.filtered(s.period(), s.length(), v, s.sort(), s.text()), actions);
        }
        boolean filtered = state.period() != Period.ALL || state.length() != Length.ALL
                || state.availability() != Availability.AVAILABLE;
        if (filtered) {
            Consumer<Navigation> reset = actions.change(s -> s.filtered(Period.ALL, Length.ALL, Availability.AVAILABLE,
                    s.sort(), s.text()));
            area.skip(1);
            area.add(() -> List.of(Row.of(Row.Segment.of(
                    key("replay-studio.gui.filter-reset.button").color(ACCENT).decorate(TextDecoration.UNDERLINED))
                    .centered().onClick(reset))));
        }
    }

    /**
     * A filter: a heading and a line with a ring for each value, which a bar surrounds while it is chosen.
     * The bar reaches one unit above its line, as the text sits high in it, so the image hangs from the
     * line above.
     */
    private static <E> void group(Canvas.Area area, String titleKey, E[] values, E chosen,
            Function<E, String> key, BiFunction<E, State, State> change, Navigation.Actions<State> actions) {
        List<Row> rows = new ArrayList<>(Heading.of(muted(key(titleKey))).rows());
        for (E value : values) {
            boolean on = value.equals(chosen);
            rows.add(Row.of(Row.Segment.of(key(key.apply(value)).color(on ? INK : INK2))
                    .onClick(actions.change(s -> change.apply(value, s)))).indented(8));
            int above = rows.size() - 2;
            rows.set(above, rows.get(above).withSprite(on ? "option_on" : "option_off", 0));
        }
        area.add(() -> rows);
    }

    private static <E extends Enum<E>> E next(E[] values, E current) {
        return values[(current.ordinal() + 1) % values.length];
    }

    /** Units the label of the sort starts further right, for its icon. */
    private static final int SORT_ICON = 14;

    private void sort(State state, Canvas canvas, Navigation.Actions<State> actions) {
        List<Row.Segment> tabs = new ArrayList<>();
        tabs.add(Row.Segment.of(key("replay-studio.gui.sort-label.title").color(INK).decorate(TextDecoration.BOLD)));
        int chosen = 0;
        for (Sort sort : Sort.values()) {
            boolean on = sort == state.sort();
            tabs.add(Row.Segment.of(key(sort.key).color(on ? ACCENT : MUTED)).natural().pad(6)
                    .onClick(actions.change(s -> s.filtered(s.period(), s.length(), s.availability(), sort, s.text()))));
            if (on) {
                chosen = tabs.size() - 1;
            }
        }
        // the icon of the sort sits in front of the label, the hint lines up with it
        Row labels = new Row(tabs, SORT_ICON, List.of());
        // one track behind all values, the chosen one set into it, thin dividers between the others
        Row top = Row.blank().withBar("tabo", labels, 1, tabs.size() - 1, 0).withBar("tab", labels, chosen, chosen, 0);
        for (int i = 1; i < tabs.size() - 1; i++) {
            if (i != chosen && i + 1 != chosen) {
                top = top.withMark("tabd", labels, i);
            }
        }
        Row hint = Row.of(Row.Segment.of(muted(key("replay-studio.gui.sort-hint.subtitle")))).indented(SORT_ICON);
        canvas.region("sort").add(Block.of(top, labels, hint, Row.blank()));
    }

    private void items(State state, Canvas canvas, Navigation.Actions<State> actions) {
        Canvas.Area area = canvas.region("items");
        if (state.failed() || state.result() == null || state.result().items().isEmpty()) {
            area.skip(6);
            area.add(() -> List.of(Row.of(Row.Segment.of(muted(key(state.failed() ? "replay-studio.gui.list-error.message" : "replay-studio.gui.list-empty.message")))
                    .width(0).centered())));
            return;
        }
        for (ReplaySummary summary : state.result().items()) {
            area.add(item(summary, state.canPlay(), actions.change(State::refreshed)));
        }
    }

    private Block item(ReplaySummary summary, boolean viewerCanPlay, Consumer<Navigation> refresh) {
        boolean playable = summary.status() == RecordingStatus.AVAILABLE && summary.compatibility().playable();
        String icon = summary.status() == RecordingStatus.FAILED ? "icon_bad" : playable ? "icon_ok" : "icon_old";
        Consumer<Navigation> details = click -> click.open(new ReplayDetailScreen(menus, summary, refresh));
        Consumer<Navigation> play = click -> {
            if (click.player().hasPermission(ReplayCommand.PLAY_PERMISSION)) {
                click.close();
                menus.play(click.player(), summary.replayId());
            }
        };
        boolean canPlay = playable && viewerCanPlay;
        Component sub = switch (summary.status()) {
            case FAILED -> key("replay-studio.gui.row-failed.message").color(BAD);
            case AVAILABLE -> playable
                    ? Component.text(MenuText.duration(summary.duration()) + "  ·  "
                            + DATE.format(summary.createdAt().atZone(ZoneId.systemDefault())) + "  ·  "
                            + MenuText.size(summary.totalBytes())).color(MUTED)
                    : key("replay-studio.gui.row-unplayable.message").color(BAD);
            default -> MenuText.progress(summary.status());
        };
        Row first = new Row(List.of(
                Row.Segment.of(Component.text(summary.title()).color(INK)).tooltip(key("replay-studio.gui.row-details.hover")).onClick(details),
                Row.Segment.of(Component.empty()).width(31).tooltip(key("replay-studio.gui.menu-play.hover")).onClick(canPlay ? play : null)),
                24, List.of());
        first = first.withSprite("row_line", 6).withSprite(icon, 4).withSprite(canPlay ? "play_on" : "play_off", 289);
        Row second = new Row(List.of(
                Row.Segment.of(sub).tooltip(key("replay-studio.gui.row-details.hover")).onClick(details),
                Row.Segment.of(Component.empty()).width(31).tooltip(key("replay-studio.gui.menu-play.hover")).onClick(canPlay ? play : null)),
                24, List.of());
        return Block.of(first, second, Row.blank());
    }

    private void pager(State state, Canvas canvas, Navigation.Actions<State> actions) {
        int page = state.page();
        Consumer<Navigation> previous = page > 0 ? actions.change(s -> s.atPage(s.page() - 1)) : null;
        Consumer<Navigation> following = state.result() != null && state.result().hasNext()
                ? actions.change(s -> s.atPage(s.page() + 1)) : null;
        canvas.region("pager").add(() -> List.of(new Row(List.of(
                Row.Segment.of(Component.empty()).width(53),
                Row.Segment.of(Component.empty()).width(36).tooltip(key("replay-studio.gui.pager-previous.hover")).onClick(previous),
                Row.Segment.of(muted(key("replay-studio.gui.pager-page.message", Argument.string("page", String.valueOf(page + 1)),
                        Argument.string("pages", String.valueOf(Math.max(state.pages(), page + 1)))))).width(128)
                        .centered(),
                Row.Segment.of(Component.empty()).width(36).tooltip(key("replay-studio.gui.pager-next.hover")).onClick(following),
                Row.Segment.of(Component.empty())), 0, List.of())));
    }
}
