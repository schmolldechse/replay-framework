package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.i18n.StudioTranslations;
import net.kyori.adventure.translation.GlobalTranslator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.diagnostics.PublishedReport;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.studio.diagnostics.DiagnosticsAuditLog;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import org.junit.jupiter.api.Test;

class ReplayReportCommandsTest {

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
    private static final String KEY = "secretkey";

    @Test
    void theAuditLogNeverHoldsTheKey() {
        PublishedReport published = uploaded();

        String line = DiagnosticsAuditLog.line(
                Instant.EPOCH, "Steve", new UUID(0, 2), ReplayReportCommands.auditEntry(published));

        assertTrue(line.contains("location=abc123"), line);
        assertTrue(line.contains("sender=Steve"), line);
        assertFalse(line.contains(KEY), line);
    }

    @Test
    void anUploadedReportIsOpenedByItsLink() {
        List<Component> lines = ReplayReportCommands.chat(uploaded());

        assertEquals(1, lines.size());
        assertTrue(clicks(lines.getFirst()).contains(
                ClickEvent.openUrl("https://viewer.example/report/abc123#k=" + KEY)));
        assertFalse(plain(lines.getFirst()).contains(KEY), "the key is only in the link");
    }

    @Test
    void aReportFileOffersItsKeyAndSaysWhyItWasNotUploaded() {
        PublishedReport published = new PublishedReport(PublishedReport.Kind.SESSION, REPLAY, "r.replayreport", KEY,
                Optional.empty(), Optional.of(Path.of("r.replayreport")), Optional.of("status 500"));

        List<Component> lines = ReplayReportCommands.chat(published);

        assertTrue(plain(lines.getFirst()).contains("status 500"));
        assertTrue(clicks(lines.getLast()).contains(ClickEvent.copyToClipboard(KEY)));
        assertTrue(ReplayReportCommands.console(published).stream().anyMatch(line -> plain(line).contains(KEY)));
    }

    private static PublishedReport uploaded() {
        return new PublishedReport(PublishedReport.Kind.REPLAY, REPLAY, "abc123", KEY,
                Optional.of(URI.create("https://viewer.example/report/abc123#k=" + KEY)),
                Optional.empty(), Optional.empty());
    }

    private static List<ClickEvent> clicks(Component component) {
        return clicksIn(GlobalTranslator.render(component, java.util.Locale.ENGLISH));
    }

    private static List<ClickEvent> clicksIn(Component component) {
        List<ClickEvent> clicks = new java.util.ArrayList<>();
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
