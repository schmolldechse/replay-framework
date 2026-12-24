package dev.voldechse.replayframework.studio.menu;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.replay.ReplayService;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.gui.Navigation;
import dev.voldechse.replayframework.studio.gui.Screens;
import dev.voldechse.replayframework.studio.message.StudioArguments;
import dev.voldechse.replayframework.studio.permission.StudioPermission;
import dev.voldechse.replayframework.studio.resourcepack.StudioResourcePackService;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.function.BiFunction;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** The menus of Replay Studio and what they need to act. */
public final class ReplayMenus {

    /** Opens a replay for a player. Failures are reported by the caller. */
    @FunctionalInterface
    public interface Opener extends BiFunction<Player, ReplayId, CompletionStage<PlaybackSession>> {
    }

    private final JavaPlugin plugin;
    private final Screens screens;
    private final ReplayService replays;
    private final Opener opener;
    private final StudioResourcePackService packs;

    public ReplayMenus(JavaPlugin plugin, Screens screens, ReplayService replays, Opener opener,
            StudioResourcePackService packs) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.screens = Objects.requireNonNull(screens, "screens");
        this.replays = Objects.requireNonNull(replays, "replays");
        this.opener = Objects.requireNonNull(opener, "opener");
        this.packs = packs;
    }

    ReplayService replays() {
        return replays;
    }

    /** Opens the list of replays. The images come with the resource pack, which is requested first. */
    public void openList(Player player) {
        if (packs == null || packs.isLoaded(player)) {
            screens.open(player, new ReplayListScreen(this));
            return;
        }
        ReplayCommand.complete(plugin, player, "replay-studio.gui.pack-failed.error", packs.request(player),
                result -> screens.open(player, new ReplayListScreen(this)));
    }

    /** Closes the menu and plays a replay, telling the player how it went. Who may not play it stays in the menu. */
    void play(Navigation click, ReplayId replayId) {
        Player player = click.player();
        if (!StudioPermission.PLAY.heldBy(player)) {
            return;
        }
        click.close();
        ReplayCommand.complete(plugin, player, "replay-studio.playback.open-failed.error",
                opener.apply(player, replayId),
                session -> player.sendMessage(Component.translatable("replay-studio.playback.replay-opened.message",
                        StudioArguments.id("id", player, session.replayId().value()))));
    }

    void tell(Player player, String key) {
        player.sendMessage(Component.translatable(key));
    }

    void fail(Player player, String key, Throwable failure) {
        ReplayCommand.reportFailure(plugin, player, key, failure);
    }
}
