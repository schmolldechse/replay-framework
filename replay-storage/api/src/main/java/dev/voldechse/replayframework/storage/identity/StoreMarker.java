package dev.voldechse.replayframework.storage.identity;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * The file that gives a store its identity.
 *
 * <p>It is written once, before the first replay, and never replaced. One that
 * cannot be read is reported and not written anew: a new identity would cut
 * the store off from every replay the catalog has in it.</p>
 */
public final class StoreMarker {

    /** Name of the file at the root of the store. */
    public static final String FILE = "store.json";

    private static final Field<UUID> ID = Codecs.UUID_CODEC.field("id");

    private StoreMarker() {
    }

    /** The content of the file for an identity. */
    public static byte[] encode(StoreId id) {
        return JsonFormat.standard().write(Document.builder().put(ID, id.value()).build(), Style.PRETTY)
                .getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Reads the content of the file.
     *
     * @throws IOException when it holds no identity
     */
    public static StoreId decode(byte[] content) throws IOException {
        try {
            if (JsonFormat.standard().read(new String(content, StandardCharsets.UTF_8)) instanceof Document marker) {
                return new StoreId(marker.require(ID));
            }
        } catch (DocumentException damaged) {
            throw new IOException(FILE + " of the store holds no identity: " + damaged.getMessage(), damaged);
        }
        throw new IOException(FILE + " of the store holds no identity");
    }
}
