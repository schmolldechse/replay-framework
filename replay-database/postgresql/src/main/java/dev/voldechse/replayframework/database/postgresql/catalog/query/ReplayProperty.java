package dev.voldechse.replayframework.database.postgresql.catalog.query;

import static dev.voldechse.replayframework.database.postgresql.schema.Tables.REPLAY;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.query.ReplayQuery.SortDirection;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import java.lang.invoke.MethodType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.SortField;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

/**
 * Something of a replay that has an order: a column, or a value of its
 * metadata. Filters and sorting only know this, so they treat both alike.
 *
 * @param field what the database compares
 * @param codec how a value stands in a document, such as a cursor
 * @param optional whether a replay may have none, it then comes after all others
 * @param <T> the type by which the database compares
 */
record ReplayProperty<T>(Field<T> field, Codec<T> codec, boolean optional) {

    /** The property a caller names by a constant of the API. */
    static ReplayProperty<?> of(ReplayQuery.SortField field) {
        return switch (field) {
            case CREATED_AT -> column(REPLAY.CREATED_AT, Codecs.INSTANT);
            case TITLE -> column(REPLAY.TITLE, Codecs.STRING);
            case DURATION -> column(REPLAY.DURATION_NANOS, Codecs.LONG);
            case STATUS -> column(REPLAY.STATUS, Codecs.enumOf(RecordingStatus.class));
            case ADAPTER_ID -> column(REPLAY.ADAPTER_ID, Codecs.STRING);
            case TOTAL_BYTES -> column(REPLAY.TOTAL_BYTES, Codecs.LONG);
        };
    }

    /**
     * The value that replays have of a metadata key.
     *
     * @throws IllegalArgumentException when values of the key have no order
     */
    static ReplayProperty<?> of(ReplayMetadataKey<?> key) {
        if (!key.queryCapabilities().supports(QueryCapabilities.Operation.ORDERING)) {
            throw new IllegalArgumentException("metadata key does not support ORDERING: " + key.key().asString());
        }
        return Scalar.of(key).property(MetadataColumn.text(key.key()));
    }

    private static <T> ReplayProperty<T> column(Field<T> column, Codec<T> codec) {
        return new ReplayProperty<>(column, codec, false);
    }

    /** Replays that have a value from the lowest to the highest one. */
    Condition between(Node lowest, Node highest) {
        return field.between(codec.decode(lowest), codec.decode(highest));
    }

    /** Replays that have exactly this value, or none if this is null. */
    Condition is(Node value) {
        return value.isNull() ? field.isNull() : field.eq(codec.decode(value));
    }

    /** Replays that come after those with this value. */
    Condition isAfter(Node value, SortDirection direction) {
        if (value.isNull()) {
            // Replays without a value are the last ones.
            return DSL.falseCondition();
        }
        T last = codec.decode(value);
        Condition after = switch (direction) {
            case ASCENDING -> field.gt(last);
            case DESCENDING -> field.lt(last);
        };
        return optional ? after.or(field.isNull()) : after;
    }

    SortField<T> sorted(SortDirection direction) {
        SortField<T> sorted = switch (direction) {
            case ASCENDING -> field.asc();
            case DESCENDING -> field.desc();
        };
        return optional ? sorted.nullsLast() : sorted;
    }

    /**
     * How PostgreSQL compares metadata values of a Java type. JSON knows only
     * text and numbers, so a time, for example, has to be made one again.
     *
     * @param read makes the type of the text that a value is
     */
    private record Scalar<T>(Function<Field<String>, Field<T>> read, Codec<T> codec) {

        private static final Scalar<String> TEXT = new Scalar<>(Function.identity(), Codecs.STRING);
        private static final Scalar<BigDecimal> NUMBER =
                new Scalar<>(text -> text.cast(SQLDataType.NUMERIC), Codecs.BIG_DECIMAL);

        private static final Map<Class<?>, Scalar<?>> BY_TYPE = Map.ofEntries(
                Map.entry(String.class, TEXT),
                Map.entry(Boolean.class, new Scalar<>(text -> text.cast(SQLDataType.BOOLEAN), Codecs.BOOLEAN)),
                Map.entry(UUID.class, new Scalar<>(text -> text.cast(SQLDataType.UUID), Codecs.UUID_CODEC)),
                Map.entry(Instant.class, new Scalar<>(text -> text.cast(SQLDataType.INSTANT), Codecs.INSTANT)),
                Map.entry(Byte.class, NUMBER),
                Map.entry(Short.class, NUMBER),
                Map.entry(Integer.class, NUMBER),
                Map.entry(Long.class, NUMBER),
                Map.entry(Float.class, NUMBER),
                Map.entry(Double.class, NUMBER),
                Map.entry(BigInteger.class, NUMBER),
                Map.entry(BigDecimal.class, NUMBER));

        static Scalar<?> of(ReplayMetadataKey<?> key) {
            Class<?> type = MethodType.methodType(key.type().rawType()).wrap().returnType();
            Scalar<?> scalar = type.isEnum() ? TEXT : BY_TYPE.get(type);
            if (scalar == null) {
                throw new IllegalArgumentException(
                        "metadata key type cannot be ordered in PostgreSQL: " + type.getName());
            }
            return scalar;
        }

        ReplayProperty<T> property(Field<String> text) {
            return new ReplayProperty<>(read.apply(text), codec, true);
        }
    }
}
