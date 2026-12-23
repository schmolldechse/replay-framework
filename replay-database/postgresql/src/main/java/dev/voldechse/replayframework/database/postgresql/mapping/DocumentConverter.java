package dev.voldechse.replayframework.database.postgresql.mapping;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import org.jooq.JSONB;
import org.jooq.impl.AbstractConverter;

/** A {@code jsonb} column holds a document. */
public final class DocumentConverter extends AbstractConverter<JSONB, Document> {

    private static final JsonFormat JSON = JsonFormat.standard();

    /** Used by the generated classes. */
    public DocumentConverter() {
        super(JSONB.class, Document.class);
    }

    @Override
    public Document from(JSONB value) {
        if (value == null) {
            return null;
        }
        try {
            Node node = JSON.read(value.data());
            if (node instanceof Document document) {
                return document;
            }
            throw new IllegalStateException("a JSON column holds " + node.kind() + ", not a document");
        } catch (DocumentException invalid) {
            throw new IllegalStateException("a JSON column holds invalid JSON: " + invalid.getMessage(), invalid);
        }
    }

    @Override
    public JSONB to(Document value) {
        return value == null ? null : JSONB.valueOf(JSON.write(value, Style.COMPACT));
    }
}
