package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.i18n.StudioTranslations;
import net.kyori.adventure.translation.GlobalTranslator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.Test;

class ReplayInspectCommandsTest {

    private static StudioTranslations translations;

    @BeforeAll
    static void translate() {
        translations = StudioTranslations.register();
    }

    @AfterAll
    static void forget() {
        translations.close();
    }

    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 1));
    private static final URI LINK = URI.create("https://viewer.example/inspect/session#k=secretkey");

    @Test
    void aPlayerOpensTheInspectorByAClickAndCanStopIt() {
        Component line = ReplayInspectCommands.chat(REPLAY, LINK).getFirst();

        assertTrue(clicks(line).contains(ClickEvent.openUrl(LINK.toString())));
        assertTrue(clicks(line).contains(ClickEvent.runCommand("/replay inspect stop")));
        assertFalse(plain(line).contains("secretkey"), "the key is only in the link");
    }

    @Test
    void theConsoleGetsTheLinkAndIsToldThatItIsLogged() {
        List<Component> lines = ReplayInspectCommands.console(REPLAY, LINK);

        assertTrue(plain(lines.getFirst()).contains(LINK.toString()));
        assertTrue(plain(lines.getLast()).contains("server log"));
    }

    @Test
    void theAuditLogNamesTheReplayAndWhatWasRead() {
        assertEquals("inspection=started replay=" + REPLAY.value(), ReplayInspectCommands.startedEntry(REPLAY));
        assertEquals("inspection=ended replay=" + REPLAY.value() + " reason=browsers_gone connections=2 packets=7",
                ReplayInspectCommands.endedEntry(REPLAY,
                        new RemoteSessionEnd(RemoteSessionEnd.Reason.BROWSERS_GONE, 2), 7));
    }

    private static List<ClickEvent> clicks(Component component) {
        return clicksIn(GlobalTranslator.render(component, java.util.Locale.ENGLISH));
    }

    private static List<ClickEvent> clicksIn(Component component) {
        List<ClickEvent> clicks = new ArrayList<>();
        if (component.clickEvent() != null) {
            clicks.add(component.clickEvent());
        }
        component.children().forEach(child -> clicks.addAll(clicksIn(child)));
        return clicks;
    }

    private static String plain(Component component) {
        return plainIn(GlobalTranslator.render(component, java.util.Locale.ENGLISH));
    }

    private static String plainIn(Component component) {
        StringBuilder text = new StringBuilder(component instanceof TextComponent node ? node.content() : "");
        component.children().forEach(child -> text.append(plainIn(child)));
        return text.toString();
    }
}
