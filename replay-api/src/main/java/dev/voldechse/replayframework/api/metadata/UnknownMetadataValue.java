package dev.voldechse.replayframework.api.metadata;

import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Node;
import java.util.Objects;
import net.kyori.adventure.key.Key;

/**
 * One stored metadata value this server cannot decode through a registered key.
 *
 * <p>This is the case when the key is not registered here, for example after
 * its plugin was removed, or when the stored value no longer matches the
 * registered codec. The raw document tree is kept so the value can be shown,
 * preserved by other mutations and removed again.</p>
 *
 * @param key canonical metadata key
 * @param raw stored JSON value
 */
public record UnknownMetadataValue(Key key, Node raw) {

    /** Validates the key and stored node. */
    public UnknownMetadataValue {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(raw, "raw");
    }

    /**
     * Returns the value as compact JSON text.
     *
     * @return compact JSON
     */
    public String display() {
        return JsonFormat.standard().write(raw, Style.COMPACT);
    }
}
