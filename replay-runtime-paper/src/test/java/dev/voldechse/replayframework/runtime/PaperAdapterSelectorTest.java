package dev.voldechse.replayframework.runtime;

import dev.voldechse.replayframework.adapter.PaperAdapterHandle;
import dev.voldechse.replayframework.adapter.PaperAdapterProvider;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperAdapterSelectorTest {

    @Test
    void selectsByProtocol() {
        var older = provider("26.2", 776);
        var newer = provider("26.3", 777);
        assertSame(older, PaperAdapterSelector.select("26.2", 776, List.of(newer, older)));
        assertSame(newer, PaperAdapterSelector.select("26.3", 777, List.of(older, newer)));
    }

    @Test
    void selectsProtocolCompatibleAdapterForHotfixVersion() {
        var older = provider("26.2", 776);
        var newer = provider("26.3", 777);
        assertSame(newer, PaperAdapterSelector.select("26.3.1", 777, List.of(older, newer)));
    }

    @Test
    void prefersExactHotfixAdapterOverProtocolCompatibleAdapter() {
        var base = provider("26.3", 777);
        var hotfix = provider("26.3.1", 777);
        assertSame(hotfix, PaperAdapterSelector.select("26.3.1", 777, List.of(base, hotfix)));
    }

    @Test
    void rejectsAmbiguousProtocolMatchesWithoutExactVersion() {
        var base = provider("26.3", 777);
        var hotfix = provider("26.3.1", 777);
        var failure = assertThrows(IllegalStateException.class,
                () -> PaperAdapterSelector.select("26.3.2", 777, List.of(base, hotfix)));
        assertTrue(failure.getMessage().contains("protocol 777"));
    }

    @Test
    void rejectsAmbiguousExactVersions() {
        assertThrows(IllegalStateException.class, () -> PaperAdapterSelector.select(
                "26.3", 777, List.of(provider("26.3", 777), provider("26.3", 777))));
    }

    @Test
    void fallsBackToExactVersionForLegacyProvider() {
        var legacy = provider("26.3", PaperAdapterProvider.UNKNOWN_PROTOCOL);
        assertSame(legacy, PaperAdapterSelector.select("26.3", 777, List.of(legacy)));
        assertThrows(IllegalStateException.class,
                () -> PaperAdapterSelector.select("26.3.1", 777, List.of(legacy)));
    }

    @Test
    void usesExactVersionWhenServerProtocolIsUnknown() {
        var older = provider("26.2", 776);
        var newer = provider("26.3", 777);
        assertSame(newer, PaperAdapterSelector.select(
                "26.3", PaperAdapterProvider.UNKNOWN_PROTOCOL, List.of(older, newer)));
    }

    @Test
    void reportsMissingVersionAndProtocol() {
        var failure = assertThrows(IllegalStateException.class,
                () -> PaperAdapterSelector.select("26.4", 778, List.of(provider("26.3", 777))));
        assertTrue(failure.getMessage().contains("26.4"));
        assertTrue(failure.getMessage().contains("778"));
    }

    @Test
    void providerProtocolVersionIsUnknownByDefault() {
        PaperAdapterProvider provider = new PaperAdapterProvider() {
            @Override
            public String minecraftVersion() {
                return "26.3";
            }

            @Override
            public PaperAdapterHandle open(
                    JavaPlugin plugin, java.time.Duration checkpointTickBudget, Consumer<Throwable> failures) {
                throw new AssertionError("selection must not initialize NMS or allocate resources");
            }
        };
        assertEquals(PaperAdapterProvider.UNKNOWN_PROTOCOL, provider.protocolVersion());
    }

    private static PaperAdapterProvider provider(String version, int protocol) {
        return new PaperAdapterProvider() {
            @Override
            public String minecraftVersion() {
                return version;
            }

            @Override
            public int protocolVersion() {
                return protocol;
            }

            @Override
            public PaperAdapterHandle open(
                    JavaPlugin plugin, java.time.Duration checkpointTickBudget, Consumer<Throwable> failures) {
                throw new AssertionError("selection must not initialize NMS or allocate resources");
            }
        };
    }
}
