package dev.voldechse.replayframework.runtime.adapter;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.provider.TestedRelease;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AdapterLoaderTest {

    private static final TreeSet<String> AVAILABLE = new TreeSet<>(List.of("26.2", "26.3"));

    @Test
    void anAdapterServesItsVersionAndEveryHotfix() {
        assertEquals("26.2", AdapterLoader.adapterVersion("26.2", AVAILABLE));
        assertEquals("26.3", AdapterLoader.adapterVersion("26.3", AVAILABLE));
        assertEquals("26.3", AdapterLoader.adapterVersion("26.3.1", AVAILABLE));
        assertEquals("26.3", AdapterLoader.adapterVersion("26.3.12", AVAILABLE));
    }

    @Test
    void otherVersionsAndPreviewsAreRefusedWithWhatIsSupported() {
        for (String running : List.of("26.4", "26.4.1", "26.30", "27.3", "26.3-rc-1", "26w14a")) {
            IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> AdapterLoader.adapterVersion(running, AVAILABLE), running);
            assertEquals("there is no replay adapter for Minecraft " + running
                    + "; supported are 26.2, 26.3 and their hotfixes", refused.getMessage());
        }
    }

    @Test
    void aServerThatLacksWhatTheAdapterUsesIsRefusedByName() {
        assertDoesNotThrow(() -> AdapterLoader.requireFits("26.3", "26.3.1", new TreeSet<>()));

        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> AdapterLoader.requireFits("26.3", "26.3.1", new TreeSet<>(List.of("a.B.c()V"))));
        assertEquals("the adapter for Minecraft 26.3 does not fit Minecraft 26.3.1, which lacks a.B.c()V",
                refused.getMessage());

        TreeSet<String> many = new TreeSet<>(IntStream.range(0, 30).mapToObj(i -> "member" + i).toList());
        assertTrue(assertThrows(IllegalStateException.class, () -> AdapterLoader.requireFits("26.3", "26.3.1", many))
                .getMessage().endsWith(" and 22 more"));
    }

    @Test
    void aHotfixIsTestedOnlyWhenTheAdapterNamesIt() {
        List<TestedRelease> releases = List.of(new TestedRelease("26.4", 778), new TestedRelease("26.4.1", 779));

        assertTrue(AdapterLoader.tested("26.4", releases));
        assertTrue(AdapterLoader.tested("26.4.1", releases));
        assertFalse(AdapterLoader.tested("26.4.2", releases));
    }
}
