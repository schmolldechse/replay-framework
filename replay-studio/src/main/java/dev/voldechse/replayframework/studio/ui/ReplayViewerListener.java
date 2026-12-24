package dev.voldechse.replayframework.studio.ui;

import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

/** Single Paper event boundary for the viewer menus and playback controls. */
public final class ReplayViewerListener implements Listener, AutoCloseable {
    private final JavaPlugin plugin;
    private final PlaybackHotbar hotbar;
    private final PlaybackStatusRenderer renderer;
    private final ViewerLifecycle environment;
    private final StudioItemModels models;
    private final RecordedPlayerMenu playerMenu;
    private final SubjectMenu subjectMenu;
    private final AtomicBoolean registered = new AtomicBoolean();
    private final AtomicBoolean closing = new AtomicBoolean();

    public ReplayViewerListener(
            JavaPlugin plugin,
            PlaybackHotbar hotbar,
            PlaybackStatusRenderer renderer,
            ViewerLifecycle environment,
            StudioItemModels models,
            RecordedPlayerMenu playerMenu,
            SubjectMenu subjectMenu) {
        this.subjectMenu = Objects.requireNonNull(subjectMenu, "subjectMenu");
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.hotbar = Objects.requireNonNull(hotbar, "hotbar");
        this.renderer = Objects.requireNonNull(renderer, "renderer");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.models = Objects.requireNonNull(models, "models");
        this.playerMenu = Objects.requireNonNull(playerMenu, "playerMenu");
    }

    /** Registers the listener at most once. */
    public void register() {
        if (closing.get()) {
            return;
        }
        if (registered.compareAndSet(false, true)) {
            PluginManager pluginManager = plugin.getServer().getPluginManager();
            pluginManager.registerEvents(this, plugin);
        }
    }

    @Override
    public void close() {
        if (closing.compareAndSet(false, true)
                && registered.compareAndSet(true, false)) {
            HandlerList.unregisterAll(this);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryClick(InventoryClickEvent event) {
        if (closing.get() || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (subjectMenu.owns(top, player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (playerMenu.owns(top, player.getUniqueId())) {
            event.setCancelled(true);
            int slot = event.getRawSlot();
            if (slot >= 0 && slot < top.getSize()) {
                playerMenu.click(player, top.getItem(slot), event.isRightClick());
            }
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (closing.get() || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Inventory top = event.getView().getTopInventory();
        if (playerMenu.owns(top, player.getUniqueId()) || subjectMenu.owns(top, player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerInteract(PlayerInteractEvent event) {
        // Viewer worlds are empty on the server. A click on a block of the replay is followed by one into the air.
        if (closing.get() || event.getHand() != EquipmentSlot.HAND || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        handleControl(event.getItem(), player, player.getInventory().getHeldItemSlot(), event::setCancelled);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        if (closing.get()) {
            return;
        }
        Player player = event.getPlayer();
        handleControl(
                event.getItemDrop().getItemStack(),
                player,
                player.getInventory().getHeldItemSlot(),
                event::setCancelled);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerSwapHandItems(PlayerSwapHandItemsEvent event) {
        if (closing.get()) {
            return;
        }
        Player player = event.getPlayer();
        handleControl(
                player.getInventory().getItemInMainHand(),
                player,
                player.getInventory().getHeldItemSlot(),
                event::setCancelled);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (closing.get() || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        subjectMenu.closed(event.getInventory());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerQuit(PlayerQuitEvent event) {
        if (!closing.get()) {
            UUID viewerId = event.getPlayer().getUniqueId();
            hotbar.clear(viewerId);
            renderer.clear(viewerId);
            // The viewer lifecycle restores a viewer who quits on its own.
        }
    }

    private void handleControl(
            ItemStack item,
            Player player,
            int slot,
            java.util.function.Consumer<Boolean> cancel) {
        if (!environment.isViewer(player.getUniqueId())) {
            return;
        }
        Optional<StudioItemModels.HotbarAction> action = models.controlAction(item)
                .filter(value -> models.item(value).slot() == slot)
                .or(() -> models.controlActionAtSlot(item, slot));
        action.ifPresent(value -> {
            cancel.accept(true);
            hotbar.handle(player, value);
        });
    }
}
