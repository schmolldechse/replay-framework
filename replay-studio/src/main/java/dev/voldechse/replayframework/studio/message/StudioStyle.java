package dev.voldechse.replayframework.studio.message;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;

/**
 * Every color of Replay Studio, as tags named after their meaning. The
 * language bundles use these tags and no colors of their own; Java sets no
 * colors at all.
 *
 * <table>
 * <caption>Tags</caption>
 * <tr><td>{@code <prefix>}</td><td>starts a chat message</td></tr>
 * <tr><td>{@code <highlight>}</td><td>the one thing to look at, such as a command</td></tr>
 * <tr><td>{@code <muted>}</td><td>asides and labels</td></tr>
 * <tr><td>{@code <success>}, {@code <warning>}, {@code <error>}</td><td>a word that tells a state</td></tr>
 * <tr><td>{@code <button>}</td><td>something to click</td></tr>
 * </table>
 */
public final class StudioStyle {

    /** The accent of the logo, light enough for the chat background. */
    private static final TextColor ACCENT = TextColor.color(0xA5A0F5);

    private StudioStyle() {
    }

    /**
     * The parser of the bundles: the tags above, decorations, new lines and hovers.
     *
     * @return the parser
     */
    public static MiniMessage miniMessage() {
        Component prefix = Component.text("Replay ", ACCENT)
                .append(Component.text("»", NamedTextColor.DARK_GRAY));
        return MiniMessage.builder()
                .tags(TagResolver.resolver(
                        StandardTags.decorations(),
                        StandardTags.newline(),
                        StandardTags.hoverEvent(),
                        TagResolver.resolver("prefix", Tag.selfClosingInserting(prefix)),
                        color("highlight", 0xBCB8F8),
                        color("muted", 0x98968F),
                        color("success", 0x0CA30C),
                        color("warning", 0xFAB219),
                        color("error", 0xD03B3B),
                        TagResolver.resolver("button", Tag.styling(
                                builder -> builder.color(ACCENT)
                                        .decorate(net.kyori.adventure.text.format.TextDecoration.UNDERLINED)))))
                .build();
    }

    private static TagResolver color(String name, int rgb) {
        return TagResolver.resolver(name, Tag.styling(TextColor.color(rgb)));
    }
}
