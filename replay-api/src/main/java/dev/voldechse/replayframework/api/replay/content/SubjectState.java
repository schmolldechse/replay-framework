package dev.voldechse.replayframework.api.replay.content;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import net.kyori.adventure.key.Key;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

/**
 * The state of a subject at one position of a replay: what a client knows
 * about itself, or what it would see when opening the subject.
 *
 * <p>The state is made of aspects. An aspect is one kind of state with one
 * value type, named by an {@link Aspect}: a player has its hotbar, its
 * inventory, its equipment, its health and its experience; a chest minecart
 * or a llama has a container. Read one with {@link #aspect(Aspect)}, or show
 * all item sections in order with {@link #sections()}. A subject has the
 * aspects that were recorded for it and no others.</p>
 */
public final class SubjectState {

    /** Worn and held items by slot. */
    public static final Aspect<Equipment> EQUIPMENT = new Aspect<>(Key.key("minecraft:equipment"), Equipment.class);
    /** The hotbar, with its selected slot. */
    public static final Aspect<Section> HOTBAR = new Aspect<>(Key.key("minecraft:hotbar"), Section.class);
    /** The inventory without the hotbar. */
    public static final Aspect<Section> INVENTORY = new Aspect<>(Key.key("minecraft:inventory"), Section.class);
    /** The content of a container the subject carries. */
    public static final Aspect<Section> CONTAINER = new Aspect<>(Key.key("minecraft:container"), Section.class);
    /** Health and food. */
    public static final Aspect<Vitals> VITALS = new Aspect<>(Key.key("minecraft:vitals"), Vitals.class);
    /** Experience. */
    public static final Aspect<Experience> EXPERIENCE = new Aspect<>(Key.key("minecraft:experience"), Experience.class);

    /** The status effects, as they were last sent to the subject. */
    public static final Aspect<Effects> EFFECTS = new Aspect<>(Key.key("minecraft:effects"), Effects.class);

    private final Map<Key, Object> aspects;

    private SubjectState(Map<Key, Object> aspects) {
        this.aspects = Collections.unmodifiableMap(new LinkedHashMap<>(aspects));
    }

    /** {@return a builder of a state with no aspects} */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * {@return the value of an aspect, if the subject has it}
     *
     * @param aspect the kind of state
     * @param <T> the type of its value
     */
    public <T> Optional<T> aspect(Aspect<T> aspect) {
        Objects.requireNonNull(aspect, "aspect");
        return Optional.ofNullable(aspects.get(aspect.id())).map(aspect.type()::cast);
    }

    /** {@return whether the subject has no aspect at all} */
    public boolean isEmpty() {
        return aspects.isEmpty();
    }

    /** {@return the item sections the subject has, in the order they were added} */
    public List<Section> sections() {
        return aspects.values().stream()
                .filter(Section.class::isInstance)
                .map(Section.class::cast)
                .toList();
    }

    /**
     * A kind of state.
     *
     * @param id its name
     * @param type the type of its value
     * @param <T> the type of its value
     */
    public record Aspect<T>(Key id, Class<T> type) {
        /** Validates that every part is present. */
        public Aspect {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(type, "type");
        }
    }

    /** Collects the aspects of one state. */
    public static final class Builder {
        private final Map<Key, Object> aspects = new LinkedHashMap<>();

        private Builder() {
        }

        /**
         * Sets the value of an aspect; a later call replaces an earlier one.
         *
         * @param aspect the kind of state
         * @param value its value
         * @param <T> the type of the value
         * @return this builder
         */
        public <T> Builder put(Aspect<T> aspect, T value) {
            Objects.requireNonNull(aspect, "aspect");
            aspects.put(aspect.id(), aspect.type().cast(Objects.requireNonNull(value, "value")));
            return this;
        }

        /** {@return the state} */
        public SubjectState build() {
            return new SubjectState(aspects);
        }
    }

    /**
     * Worn and held items by slot.
     *
     * @param items the item of each slot; empty slots are left out
     */
    public record Equipment(Map<EquipmentSlot, ItemStack> items) {
        /** Copies the items. */
        public Equipment {
            Objects.requireNonNull(items, "items");
            Map<EquipmentSlot, ItemStack> copy = new EnumMap<>(EquipmentSlot.class);
            items.forEach((slot, item) -> copy.put(
                    Objects.requireNonNull(slot, "slot"), Objects.requireNonNull(item, "item").clone()));
            items = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * One named group of item slots.
     *
     * @param id what the section is, such as {@link #HOTBAR}
     * @param items one entry per slot; an empty slot holds an empty item
     * @param selected the selected slot, for a section that has one
     */
    public record Section(Key id, List<ItemStack> items, OptionalInt selected) {
        /** Copies the items and validates the selected slot. */
        public Section {
            Objects.requireNonNull(id, "id");
            items = Objects.requireNonNull(items, "items").stream()
                    .map(item -> Objects.requireNonNull(item, "item").clone())
                    .toList();
            Objects.requireNonNull(selected, "selected");
            if (selected.isPresent() && (selected.getAsInt() < 0 || selected.getAsInt() >= items.size())) {
                throw new IllegalArgumentException("selected slot is outside the section");
            }
        }
    }

    /**
     * Health and food.
     *
     * @param health current health points
     * @param food food level, 0 to 20
     * @param saturation saturation level
     */
    public record Vitals(double health, int food, float saturation) {
    }

    /**
     * Status effects.
     *
     * @param effects the active effects; each holds the time it had left when it was last sent
     */
    public record Effects(List<PotionEffect> effects) {
        /** Copies the effects. */
        public Effects {
            effects = List.copyOf(Objects.requireNonNull(effects, "effects"));
        }
    }

    /**
     * Experience.
     *
     * @param level experience level
     * @param progress progress to the next level, 0 to 1
     * @param total total experience points
     */
    public record Experience(int level, float progress, int total) {
    }
}
