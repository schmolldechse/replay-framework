package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.i18n.StudioTranslations;
import net.kyori.adventure.translation.GlobalTranslator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.editor.MetadataFieldChange;
import dev.voldechse.replayframework.api.metadata.editor.MetadataProposal;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.junit.jupiter.api.Test;

class ReplayEditCommandsTest {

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
    private static final URI LINK = URI.create("https://viewer.example/edit/session#k=secretkey");
    private static final String LONG = "x".repeat(ReplayEditCommands.SHOWN_CHARACTERS + 1);
    private static final MetadataProposal PROPOSAL = new MetadataProposal("ABCD2345", 3, List.of(
            new MetadataFieldChange("title", Optional.of("Final"), Optional.of(LONG)),
            new MetadataFieldChange("example:arena", Optional.of("\"castle\""), Optional.empty())));

    @Test
    void aPlayerOpensTheEditorByAClickAndCanStopIt() {
        Component line = ReplayEditCommands.chat(REPLAY, LINK).getFirst();

        assertTrue(clicks(line).contains(ClickEvent.openUrl(LINK.toString())));
        assertTrue(clicks(line).contains(ClickEvent.runCommand("/replay edit stop")));
        assertFalse(plain(line).contains("secretkey"), "the key is only in the link");
    }

    @Test
    void theNoticeOfAProposalDoesNotRevealACode() {
        Component notice = ReplayEditCommands.proposed(REPLAY);

        assertTrue(clicks(notice).isEmpty(), "nothing to confirm from the notice");
        assertFalse(plain(notice).contains(PROPOSAL.code()));
    }

    @Test
    void aReviewShowsOldAndNewAndConfirmsByAClick() {
        List<Component> lines = ReplayEditCommands.review(REPLAY, PROPOSAL, true);

        assertTrue(plain(lines.get(1)).startsWith("  title: Final → xxx"));
        assertFalse(plain(lines.get(1)).contains(LONG), "long values are cut");
        assertTrue(hovers(lines.get(1)).contains(LONG), "and complete on hover");
        assertEquals("  example:arena: \"castle\" → (removed)", plain(lines.get(2)));
        assertEquals(List.of(
                        ClickEvent.runCommand("/replay edit confirm ABCD2345"),
                        ClickEvent.runCommand("/replay edit discard ABCD2345")),
                clicks(lines.getLast()));
    }

    @Test
    void theConsoleReadsWholeValuesAndTheCommands() {
        List<Component> lines = ReplayEditCommands.review(REPLAY, PROPOSAL, false);

        assertTrue(plain(lines.get(1)).contains(LONG));
        assertTrue(plain(lines.getLast()).contains("replay edit confirm ABCD2345"));
    }

    @Test
    void theAuditLogNamesTheFieldsAndNoValues() {
        assertEquals("edit=applied replay=" + REPLAY.value() + " revision=4 fields=title,example:arena",
                ReplayEditCommands.appliedEntry(REPLAY, 4, PROPOSAL));
        assertEquals("edit=ended replay=" + REPLAY.value() + " reason=stopped connections=1",
                ReplayEditCommands.endedEntry(REPLAY,
                        new RemoteSessionEnd(RemoteSessionEnd.Reason.STOPPED, 1)));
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

    private static List<String> hovers(Component component) {
        return hoversIn(GlobalTranslator.render(component, java.util.Locale.ENGLISH));
    }

    private static List<String> hoversIn(Component component) {
        List<String> hovers = new ArrayList<>();
        HoverEvent<?> hover = component.hoverEvent();
        if (hover != null && hover.value() instanceof Component text) {
            hovers.add(plainIn(text));
        }
        component.children().forEach(child -> hovers.addAll(hoversIn(child)));
        return hovers;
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
