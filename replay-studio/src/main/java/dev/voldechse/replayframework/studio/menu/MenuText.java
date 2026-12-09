package dev.voldechse.replayframework.studio.menu;

import java.time.Duration;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.ComponentLike;

/** Colours, translations and formats the menus share. */
final class MenuText {

    /** The font of the identity: Inter, a TrueType font of the pack. */
    static final net.kyori.adventure.key.Key BRAND = net.kyori.adventure.key.Key.key("replay_studio", "brand");
    static final TextColor INK = TextColor.color(0xF0EFEC);
    static final TextColor INK2 = TextColor.color(0xC3C2B7);
    static final TextColor MUTED = TextColor.color(0x98968F);
    static final TextColor ACCENT = TextColor.color(0xA5A0F5);
    static final TextColor BAD = TextColor.color(0xF08080);

    private MenuText() {
    }

    static Component key(String name, ComponentLike... arguments) {
        return Component.translatable(name, arguments);
    }

    /** The line that tells how far a replay that is neither available nor failed has come. */
    static Component progress(dev.voldechse.replayframework.api.recording.RecordingStatus status) {
        return muted(switch (status) {
            case INITIALIZING -> key("replay-studio.gui.row-initializing.message");
            case RECORDING -> key("replay-studio.gui.row-recording.message");
            case FINALIZING -> key("replay-studio.gui.row-finalizing.message");
            default -> key("replay-studio.gui.row-deleting.message");
        });
    }

    static Component ink(Component text) {
        return text.color(INK);
    }

    static Component muted(Component text) {
        return text.color(MUTED);
    }

    static String duration(Duration duration) {
        long seconds = duration.toSeconds();
        long hours = seconds / 3600;
        long minutes = seconds % 3600 / 60;
        return hours > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds % 60)
                : String.format(Locale.ROOT, "%d:%02d", minutes, seconds % 60);
    }

    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes / 1024.0;
        String[] units = {"KB", "MB", "GB"};
        int unit = 0;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, value < 10 ? "%.1f %s" : "%.0f %s", value, units[unit]);
    }
}
