package dev.voldechse.replayframework.database.postgresql.catalog.query;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * Where a page ended. The caller gets it as text, which means nothing to them,
 * and sends it back for the next page.
 *
 * @param order the order it belongs to
 * @param values what the last replay has under each part of the order; null where it has nothing
 * @param last the last replay, which decides between those that are equal otherwise
 */
record PageCursor(List<String> order, List<Node> values, ReplayId last) {

    private static final Field<List<String>> ORDER = Codecs.listOf(Codecs.STRING).field("order");
    private static final Field<ArrayNode> VALUES = Codecs.ARRAY.field("values");
    private static final Field<UUID> LAST = Codecs.UUID_CODEC.field("last");

    String write() {
        Document content = Document.builder()
                .put(ORDER, order)
                .put(VALUES, ArrayNode.of(values))
                .put(LAST, last.value())
                .build();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                JsonFormat.standard().write(content, Style.COMPACT).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads what a caller sends back.
     *
     * @throws IllegalArgumentException when it is no cursor
     */
    static PageCursor read(String text) {
        try {
            String content = new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8);
            if (JsonFormat.standard().read(content) instanceof Document cursor) {
                return new PageCursor(cursor.require(ORDER), cursor.require(VALUES).elements(),
                        new ReplayId(cursor.require(LAST)));
            }
        } catch (RuntimeException damaged) {
            throw new IllegalArgumentException("invalid replay page cursor", damaged);
        }
        throw new IllegalArgumentException("invalid replay page cursor");
    }
}
