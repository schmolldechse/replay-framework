package dev.voldechse.replayframework.database.postgresql.catalog.query;

import static dev.voldechse.replayframework.database.postgresql.schema.Tables.REPLAY;

import dev.voldechse.replayframework.api.document.node.Document;
import net.kyori.adventure.key.Key;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.JSONB;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

/** Questions to the column {@code replay.metadata}, which holds the values under the names of their keys. */
public final class MetadataColumn {

    /** The column without its converter: jOOQ offers the JSON operators for {@code JSONB} only. */
    private static final Field<JSONB> METADATA = REPLAY.METADATA.coerce(SQLDataType.JSONB);

    private MetadataColumn() {
    }

    /** Whether a replay has a value of the key. The index on the column answers it. */
    static Condition has(Key key) {
        return DSL.jsonbKeyExists(METADATA, key.asString());
    }

    /** Whether the metadata contains a part of a tree. The index on the column answers it. */
    static Condition contains(Document part) {
        return METADATA.contains(DSL.val(part, REPLAY.METADATA).coerce(SQLDataType.JSONB));
    }

    /** The value of a key as text, null when there is none. */
    public static Field<String> text(Key key) {
        return DSL.jsonbGetAttributeAsText(METADATA, key.asString());
    }

    /** Whether the value of a key is text, and not a number or a tree. */
    public static Condition holdsText(Key key) {
        return DSL.function("jsonb_typeof", String.class, DSL.jsonbGetAttribute(METADATA, key.asString()))
                .eq("string");
    }
}
