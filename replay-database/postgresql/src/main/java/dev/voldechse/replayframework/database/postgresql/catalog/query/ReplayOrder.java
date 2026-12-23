package dev.voldechse.replayframework.database.postgresql.catalog.query;

import static dev.voldechse.replayframework.database.postgresql.schema.Tables.REPLAY;

import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NullNode;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.query.ReplayQuery.FixedSort;
import dev.voldechse.replayframework.api.query.ReplayQuery.MetadataSort;
import dev.voldechse.replayframework.api.query.ReplayQuery.SortDirection;
import dev.voldechse.replayframework.api.query.ReplayQuery.SortSpec;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import java.util.ArrayList;
import java.util.List;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.OrderField;
import org.jooq.Record;
import org.jooq.SelectField;
import org.jooq.impl.DSL;

/**
 * In which order the replays of a query come, and which of them follow a page.
 *
 * <p>A page is found by the values of the replay it follows and not by a
 * number to skip. A replay that is added or deleted meanwhile moves no other
 * one across the border of a page, and the last page costs no more than the
 * first.</p>
 */
public final class ReplayOrder {

    /** Without an order, the newest replay comes first. */
    private static final List<SortSpec> NEWEST_FIRST =
            List.of(new FixedSort(ReplayQuery.SortField.CREATED_AT, SortDirection.DESCENDING));

    private final List<Part<?>> parts;

    private ReplayOrder(List<Part<?>> parts) {
        this.parts = List.copyOf(parts);
    }

    /**
     * The order of a query.
     *
     * @throws IllegalStateException when nobody has registered a key of the query
     * @throws IllegalArgumentException when values of a key have no order
     */
    public static ReplayOrder of(ReplayQuery query, MetadataRegistry registry) {
        List<Part<?>> parts = new ArrayList<>();
        for (SortSpec sort : query.sort().isEmpty() ? NEWEST_FIRST : query.sort()) {
            String key = "sort_" + parts.size();
            parts.add(switch (sort) {
                case FixedSort(var field, var direction) ->
                        new Part<>(key, field.name(), ReplayProperty.of(field), direction);
                case MetadataSort(ReplayMetadataKey<?> metadata, var direction) ->
                        new Part<>(key, metadata.key().asString(),
                                ReplayProperty.of(registry.require(metadata).definition()), direction);
            });
        }
        return new ReplayOrder(parts);
    }

    /** What the database sorts by. The ID decides between replays that are equal otherwise. */
    public List<OrderField<?>> fields() {
        List<OrderField<?>> fields = new ArrayList<>();
        parts.forEach(part -> fields.add(part.property().sorted(part.direction())));
        fields.add(REPLAY.ID.asc());
        return fields;
    }

    /**
     * What a page has to select besides the replays, for {@link #cursorAfter}.
     * These are the values the database sorted by. Computed again from the
     * metadata they could differ, for example in the digits of a time.
     */
    public List<SelectField<?>> keys() {
        return parts.stream().<SelectField<?>>map(Part::selected).toList();
    }

    /** The cursor of a page that ends with this row. */
    public String cursorAfter(Record last) {
        return new PageCursor(names(), parts.stream().map(part -> part.valueIn(last)).toList(),
                last.get(REPLAY.ID)).write();
    }

    /**
     * Which replays come after a page: those that are equal to its last one up
     * to some part of the order and come later in that part.
     *
     * @throws IllegalArgumentException when the cursor is none, or one of another order
     */
    public Condition after(String cursor) {
        PageCursor page = PageCursor.read(cursor);
        if (!page.order().equals(names()) || page.values().size() != parts.size()) {
            throw new IllegalArgumentException("cursor does not match replay query");
        }
        List<Condition> later = new ArrayList<>();
        Condition equal = DSL.noCondition();
        for (int index = 0; index < parts.size(); index++) {
            Part<?> part = parts.get(index);
            Node value = page.values().get(index);
            later.add(equal.and(part.property().isAfter(value, part.direction())));
            equal = equal.and(part.property().is(value));
        }
        later.add(equal.and(REPLAY.ID.gt(page.last())));
        return DSL.or(later);
    }

    /** Tells orders apart, so that a cursor is not used with another one. */
    private List<String> names() {
        return parts.stream().map(part -> part.name() + ' ' + part.direction()).toList();
    }

    /**
     * One part of the order.
     *
     * @param key the name under which a page selects the value
     * @param name what the caller sorts by
     */
    private record Part<T>(String key, String name, ReplayProperty<T> property, SortDirection direction) {

        Field<T> selected() {
            return property.field().as(key);
        }

        Node valueIn(Record row) {
            T value = row.get(selected());
            return value == null ? NullNode.INSTANCE : property.codec().encode(value);
        }
    }
}
