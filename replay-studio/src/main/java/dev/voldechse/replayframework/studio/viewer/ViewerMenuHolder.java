package dev.voldechse.replayframework.studio.viewer;

import org.bukkit.inventory.InventoryHolder;

/**
 * Marks the holder of a menu that Studio opens for a protected viewer. Viewer protection lets such
 * inventories open. Clicks in them stay cancelled and are handled by the menu itself.
 */
public interface ViewerMenuHolder extends InventoryHolder {
}
