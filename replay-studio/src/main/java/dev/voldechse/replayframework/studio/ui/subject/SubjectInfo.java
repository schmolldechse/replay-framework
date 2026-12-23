package dev.voldechse.replayframework.studio.ui.subject;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.translation.Argument;
import org.bukkit.Material;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;

/** What a subject wears, and the details worth a glance at it. */
final class SubjectInfo {
    /** Where the info item lies in the first row. */
    static final int SLOT = 8;

    private SubjectInfo() {
    }

    /** The worn and held items: those of the state, else those of the entity in the scene. */
    static Map<EquipmentSlot, ItemStack> equipment(Optional<RecordedEntity> entity, Optional<SubjectState> state) {
        return state.flatMap(known -> known.aspect(SubjectState.EQUIPMENT))
                .map(SubjectState.Equipment::items)
                .filter(worn -> !worn.isEmpty())
                .or(() -> entity.map(RecordedEntity::equipment))
                .orElse(Map.of());
    }

    /**
     * The info item: health, food and level of a player, health and effects of
     * a mob. The title already names the subject, and a player's effects are not
     * important enough.
     */
    static ItemStack of(Locale locale, Optional<RecordedEntity> entity, Optional<SubjectState> state) {
        List<Component> lore = new ArrayList<>();
        if (entity.isEmpty() && state.isEmpty()) {
            lore.add(Texts.line(locale, "replay-studio.subject-menu.not-in-replay.item"));
        }
        boolean vitals = state.flatMap(known -> known.aspect(SubjectState.VITALS)).isPresent();
        if (!vitals) {
            entity.filter(seen -> seen.health().isPresent()).ifPresent(seen -> {
                String max = seen.maxHealth().isPresent() ? " / " + Texts.format(seen.maxHealth().getAsDouble()) : "";
                lore.add(Texts.line(locale, "replay-studio.subject-menu.health.item",
                        Argument.string("value", Texts.format(seen.health().getAsDouble()) + max)));
            });
        }
        state.ifPresent(known -> {
            known.aspect(SubjectState.VITALS).ifPresent(found -> {
                lore.add(Texts.line(locale, "replay-studio.subject-menu.health.item",
                        Argument.string("value", Texts.format(found.health()))));
                lore.add(Texts.line(locale, "replay-studio.subject-menu.food.item",
                        Argument.string("value", String.valueOf(found.food()))));
            });
            known.aspect(SubjectState.EXPERIENCE).ifPresent(xp -> lore.add(Texts.line(locale,
                    "replay-studio.subject-menu.level.item", Argument.string("value", String.valueOf(xp.level())))));
        });
        List<PotionEffect> effects = SubjectViews.isPlayer(state)
                ? List.of()
                : state.flatMap(known -> known.aspect(SubjectState.EFFECTS))
                        .map(SubjectState.Effects::effects)
                        .or(() -> entity.map(RecordedEntity::effects))
                        .orElse(List.of());
        for (PotionEffect effect : effects) {
            lore.add(Texts.line(locale, "replay-studio.subject-menu.effect.item",
                    Argument.component("effect", Component.translatable(effect.getType().translationKey())),
                    Argument.string("level", String.valueOf(effect.getAmplifier() + 1)),
                    Argument.string("seconds", String.valueOf(effect.getDuration() / 20))));
        }
        ItemStack item = new ItemStack(Material.BOOK);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Texts.line(locale, "replay-studio.subject-menu.details.item"));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }
}
