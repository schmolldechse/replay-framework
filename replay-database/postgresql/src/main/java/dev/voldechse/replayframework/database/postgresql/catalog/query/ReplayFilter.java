package dev.voldechse.replayframework.database.postgresql.catalog.query;

import static dev.voldechse.replayframework.database.postgresql.schema.Tables.REPLAY;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.MetadataPredicate;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.query.ReplayQuery.MetadataCriterion;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.metadata.MetadataValues;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jooq.Condition;
import org.jooq.impl.DSL;

/** Which replays a query asks for. */
public final class ReplayFilter {

    private ReplayFilter() {
    }

    /**
     * The condition a replay has to meet.
     *
     * @throws IllegalStateException when nobody has registered a key of the query
     * @throws IllegalArgumentException when a key cannot be asked this way
     */
    public static Condition of(ReplayQuery query, MetadataRegistry registry) {
        List<Condition> conditions = new ArrayList<>();
        query.status().map(REPLAY.STATUS::eq).ifPresent(conditions::add);
        query.adapterId().map(REPLAY.ADAPTER_ID::eq).ifPresent(conditions::add);
        query.createdFromInclusive().map(REPLAY.CREATED_AT::ge).ifPresent(conditions::add);
        query.createdToExclusive().map(REPLAY.CREATED_AT::lt).ifPresent(conditions::add);
        query.titleEquals().map(REPLAY.TITLE::eq).ifPresent(conditions::add);
        query.textContains().map(ReplayFilter::mentions).ifPresent(conditions::add);
        query.durationAtLeast().map(Duration::toNanos).map(REPLAY.DURATION_NANOS::ge).ifPresent(conditions::add);
        query.durationBelow().map(Duration::toNanos).map(REPLAY.DURATION_NANOS::lt).ifPresent(conditions::add);
        query.metadataCriteria().forEach(criterion -> conditions.add(meets(criterion, registry)));
        return DSL.and(conditions);
    }

    /** jOOQ escapes what would be a wildcard in the text. */
    private static Condition mentions(String text) {
        return REPLAY.TITLE.containsIgnoreCase(text).or(REPLAY.DESCRIPTION.containsIgnoreCase(text));
    }

    private static Condition meets(MetadataCriterion criterion, MetadataRegistry registry) {
        ReplayMetadataKey<?> key = registry.require(criterion.key()).definition();
        MetadataPredicate<?> predicate = criterion.predicate();
        if (!key.queryCapabilities().supports(predicate.operation())) {
            throw new IllegalArgumentException("metadata key does not support %s: %s"
                    .formatted(predicate.operation(), key.key().asString()));
        }
        return switch (predicate) {
            case MetadataPredicate.Exists<?> _ -> MetadataColumn.has(key.key());
            case MetadataPredicate.EqualTo<?>(var value) -> contains(key, value);
            case MetadataPredicate.Contains<?>(var part) -> contains(key, part);
            case MetadataPredicate.OneOf<?>(var values) ->
                    DSL.or(values.stream().map(value -> contains(key, value)).toList());
            case MetadataPredicate.Between<?>(var lowest, var highest) -> ReplayProperty.of(key)
                    .between(MetadataValues.encode(key, lowest), MetadataValues.encode(key, highest));
        };
    }

    /** A single value is a tree without branches, so one question fits both. */
    private static Condition contains(ReplayMetadataKey<?> key, Object value) {
        return MetadataColumn.contains(Document.of(key.key().asString(), MetadataValues.encode(key, value)));
    }
}
