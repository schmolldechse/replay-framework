package dev.voldechse.replayframework.studio.viewer.snapshot;

import java.util.Base64;
import org.bukkit.inventory.ItemStack;

/**
 * Turns an item into text for the snapshot file and back.
 *
 * <p>{@link #paper()} uses Paper's {@code ItemStack.serializeAsBytes}, which
 * stores the data version, so Paper upgrades the item after a Minecraft
 * update.</p>
 */
public interface ItemCodec {

    /**
     * Encodes a non-empty item.
     *
     * @param item the item
     * @return the item as text
     */
    String encode(ItemStack item);

    /**
     * Decodes what {@link #encode(ItemStack)} returned.
     *
     * @param encoded the item as text
     * @return the item
     */
    ItemStack decode(String encoded);

    /** @return the codec of a running Paper server */
    static ItemCodec paper() {
        return new ItemCodec() {
            @Override
            public String encode(ItemStack item) {
                return Base64.getEncoder().encodeToString(item.serializeAsBytes());
            }

            @Override
            public ItemStack decode(String encoded) {
                return ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));
            }
        };
    }
}
