package dev.voldechse.replayframework.studio;

import org.bukkit.entity.Player;
import dev.voldechse.replayframework.studio.i18n.StudioTranslations;
import dev.voldechse.replayframework.api.ReplayFramework;
import dev.voldechse.replayframework.api.ReplayFrameworkProvider;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.resourcepack.ResourcePackSource;
import dev.voldechse.replayframework.studio.resourcepack.StudioResourcePackService;
import dev.voldechse.replayframework.studio.ui.StudioItemModels;
import dev.voldechse.replayframework.studio.ui.PlaybackHotbar;
import dev.voldechse.replayframework.studio.ui.RecordedPlayerMenu;
import dev.voldechse.replayframework.studio.ui.SubjectMenu;
import dev.voldechse.replayframework.studio.ui.PlaybackStatusRenderer;
import dev.voldechse.replayframework.studio.gui.Screens;
import dev.voldechse.replayframework.studio.gui.Theme;
import dev.voldechse.replayframework.studio.gui.layout.Layouts;
import dev.voldechse.replayframework.studio.menu.ReplayMenus;
import dev.voldechse.replayframework.studio.ui.ReplayOpener;
import dev.voldechse.replayframework.studio.ui.ReplayViewerListener;
import dev.voldechse.replayframework.studio.viewer.ViewerLifecycle;
import dev.voldechse.replayframework.studio.viewer.ViewerRecovery;
import dev.voldechse.replayframework.studio.viewer.snapshot.ItemCodec;
import dev.voldechse.replayframework.studio.viewer.snapshot.PlayerSnapshots;
import dev.voldechse.replayframework.studio.viewer.snapshot.SnapshotStore;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** Paper entry point for the Studio integration. */
public final class ReplayStudioPlugin extends JavaPlugin {


    /** How long a client has to accept, download and load the resource pack. */
    private static final Duration PACK_TIMEOUT = Duration.ofSeconds(15);

    private static final ReplayMetadataKey<String> CATEGORY_KEY = createCategoryKey();
    private static final long FRAMEWORK_WAIT_TICKS = 20L * 30L;

    private final AtomicReference<ReplayCommand.Context> commandContext = new AtomicReference<>();
    private final AtomicReference<Optional<ReplayOpener>> openerReference =
            new AtomicReference<>(Optional.empty());
    private final AtomicReference<Optional<ReplayMenus>> menusReference =
            new AtomicReference<>(Optional.empty());
    private final AtomicBoolean closing = new AtomicBoolean();
    private ReplayCommand replayCommand;
    private BukkitTask initializationTask;
    private StudioResourcePackService resourcePackService;
    private ViewerLifecycle viewerEnvironment;
    private ViewerRecovery recovery;
    private PlaybackHotbar playbackHotbar;
    private PlaybackStatusRenderer statusRenderer;
    private SubjectMenu subjectMenu;
    private ReplayOpener replayOpener;
    private ReplayViewerListener viewerListener;
    private Screens screens;
    private long frameworkWaitTicks;
    private StudioTranslations translations;

    @Override
    public void onEnable() {
        translations = StudioTranslations.register();
        // Players left in playback state by a crash are restored first, even
        // before the framework is available.
        recovery = new ViewerRecovery(
                new SnapshotStore(getDataFolder().toPath().resolve("viewer-snapshots")),
                PlayerSnapshots.standard(ItemCodec.paper()),
                getLogger());
        recovery.start(this);
        replayCommand = new ReplayCommand(this, commandContext::get, openerReference::get, menusReference::get);
        replayCommand.listeners()
                .forEach(listener -> getServer().getPluginManager().registerEvents(listener, this));
        getLifecycleManager().registerEventHandler(
                LifecycleEvents.COMMANDS,
                event -> event.registrar().register(replayCommand.buildTree(), "replay"));
        initializationTask = getServer().getScheduler().runTaskTimer(
                this,
                this::initializeServicesWhenAvailable,
                1L,
                1L);
    }

    @Override
    public void onDisable() {
        if (!closing.compareAndSet(false, true)) {
            return;
        }
        BukkitTask task = initializationTask;
        if (task != null) {
            task.cancel();
            initializationTask = null;
        }
        commandContext.set(null);
        openerReference.set(Optional.empty());
        menusReference.set(Optional.empty());
        ReplayViewerListener listener = viewerListener;
        viewerListener = null;
        if (listener != null) {
            listener.close();
        }
        if (screens != null) {
            screens.close();
            screens = null;
        }
        PlaybackStatusRenderer renderer = statusRenderer;
        statusRenderer = null;
        if (renderer != null) {
            renderer.close();
        }
        SubjectMenu menu = subjectMenu;
        subjectMenu = null;
        if (menu != null) {
            menu.close();
        }
        ReplayOpener opener = replayOpener;
        replayOpener = null;
        if (opener != null) {
            opener.close();
        }
        PlaybackHotbar hotbar = playbackHotbar;
        playbackHotbar = null;
        if (hotbar != null) {
            hotbar.close();
        }
        if (replayCommand != null) {
            replayCommand.close();
        }
        ViewerLifecycle environment = viewerEnvironment;
        viewerEnvironment = null;
        if (environment != null) {
            environment.close(); // restores every viewer before Paper saves them
        }
        ViewerRecovery currentRecovery = recovery;
        recovery = null;
        if (currentRecovery != null) {
            currentRecovery.stop();
        }
        StudioResourcePackService packService = resourcePackService;
        resourcePackService = null;
        if (packService != null) {
            packService.close();
        }
        if (translations != null) {
            translations.close();
            translations = null;
        }
    }

    private void initializeServicesWhenAvailable() {
        if (closing.get() || commandContext.get() != null) {
            return;
        }
        ReplayFramework framework = findFramework();
        if (framework == null) {
            if (++frameworkWaitTicks >= FRAMEWORK_WAIT_TICKS) {
                getLogger().severe("Replay Framework service was not published during enable");
                getServer().getPluginManager().disablePlugin(this);
            }
            return;
        }
        frameworkWaitTicks = 0L;

        Map<String, ReplayMetadataKey<?>> metadataKeys = registerStudioMetadata(framework);
        Optional<ViewerLifecycle> environment = Optional.empty();
        try {
            StudioItemModels models = StudioItemModels.load(this);
            ViewerLifecycle createdEnvironment = createViewerEnvironment(framework, models);
            SubjectMenu createdSubjectMenu = new SubjectMenu(this, createdEnvironment, framework.events());
            subjectMenu = createdSubjectMenu;
            RecordedPlayerMenu playerMenu = new RecordedPlayerMenu(
                    this, createdEnvironment, models, createdSubjectMenu);
            PlaybackHotbar hotbar = new PlaybackHotbar(this, createdEnvironment, models, playerMenu);
            playbackHotbar = hotbar;
            Layouts layouts = Layouts.load(getResource("gui-layout.properties"));
            PlaybackStatusRenderer renderer = new PlaybackStatusRenderer(
                    this, framework.events(), createdEnvironment, hotbar, layouts);
            statusRenderer = renderer;
            ReplayOpener opener = new ReplayOpener(this, createdEnvironment, hotbar, renderer);
            replayOpener = opener;
            ReplayViewerListener listener = new ReplayViewerListener(
                    this, hotbar, renderer, createdEnvironment, models, playerMenu, createdSubjectMenu);
            viewerListener = listener;
            listener.register();
            Screens createdScreens = new Screens(
                    this,
                    layouts,
                    new Theme(TextColor.color(0xF0EFEC), TextColor.color(0xC3C2B7)));
            screens = createdScreens;
            ReplayMenus menus = new ReplayMenus(
                    this, createdScreens, framework.replays(), opener::open, resourcePackService);

            environment = Optional.of(createdEnvironment);
            openerReference.set(Optional.of(opener));
            menusReference.set(Optional.of(menus));
        } catch (RuntimeException failure) {
            closeUiAfterSetupFailure();
            environment = Optional.empty();
            getLogger().log(java.util.logging.Level.SEVERE, "Studio viewer commands remain unavailable", failure);
        }
        commandContext.set(new ReplayCommand.Context(framework, environment, metadataKeys));
        BukkitTask task = initializationTask;
        if (task != null) {
            task.cancel();
            initializationTask = null;
        }
        if (environment.isPresent()) {
            getLogger().info("Replay Studio services are ready");
        }
    }

    private ReplayFramework findFramework() {
        ReplayFramework framework = getServer().getServicesManager().load(ReplayFramework.class);
        if (framework != null) {
            return framework;
        }
        try {
            return ReplayFrameworkProvider.get();
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    private Map<String, ReplayMetadataKey<?>> registerStudioMetadata(
            ReplayFramework framework) {
        try {
            framework.metadata().register(CATEGORY_KEY);
            return Map.of(CATEGORY_KEY.key().asString().toLowerCase(Locale.ROOT), CATEGORY_KEY);
        } catch (IllegalArgumentException failure) {
            getLogger().log(java.util.logging.Level.SEVERE, "Studio metadata key registration was rejected", failure);
            return Map.of();
        }
    }

    private ViewerLifecycle createViewerEnvironment(
            ReplayFramework framework,
            StudioItemModels models) {
        FileConfiguration configuration = getConfig();
        StudioResourcePackService packService = null;
        try {
            ResourcePackSource pack = ResourcePackSource.resolve(
                    configuration.getString("resource-pack.url"),
                    configuration.getString("resource-pack.sha1"),
                    getResource("resource-pack.properties"));
            if (pack.published() && getPluginMeta().getVersion().endsWith("-SNAPSHOT")) {
                getLogger().warning("This development build has no published resource pack."
                        + " Set resource-pack.url and resource-pack.sha1 in config.yml.");
            }
            Component prompt = Component.translatable("replay-studio.resource-pack.required.message");
            packService = new StudioResourcePackService(
                    this,
                    new StudioResourcePackService.Configuration(pack.uri(), pack.sha1(), PACK_TIMEOUT, prompt));

            ViewerLifecycle environment = new ViewerLifecycle(
                    this,
                    framework.playbacks(),
                    framework.events(),
                    packService,
                    recovery,
                    new ViewerLifecycle.Configuration(
                            GameMode.ADVENTURE,
                            framework.defaults().playbackBufferOptions(),
                            Set.of("replay"),
                            models::isControlItem));
            resourcePackService = packService;
            viewerEnvironment = environment;
            return environment;
        } catch (RuntimeException failure) {
            if (packService != null) {
                packService.close();
            }
            throw failure;
        }
    }

    private void closeUiAfterSetupFailure() {
        openerReference.set(Optional.empty());
        menusReference.set(Optional.empty());
        if (viewerListener != null) {
            viewerListener.close();
            viewerListener = null;
        }
        if (screens != null) {
            screens.close();
            screens = null;
        }
        if (statusRenderer != null) {
            statusRenderer.close();
            statusRenderer = null;
        }
        if (subjectMenu != null) {
            subjectMenu.close();
            subjectMenu = null;
        }
        if (replayOpener != null) {
            replayOpener.close();
            replayOpener = null;
        }
        if (playbackHotbar != null) {
            playbackHotbar.close();
            playbackHotbar = null;
        }
        if (viewerEnvironment != null) {
            viewerEnvironment.close();
            viewerEnvironment = null;
        }
        if (resourcePackService != null) {
            resourcePackService.close();
            resourcePackService = null;
        }
    }

    private static ReplayMetadataKey<String> createCategoryKey() {
        return ReplayMetadataKey.of(
                Key.key("replay_studio", "category"),
                String.class,
                QueryCapabilities.of(QueryCapabilities.Operation.EQUALITY));
    }
}
