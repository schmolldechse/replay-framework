package dev.voldechse.replayframework.studio.ui.subject;

import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.Locale;
import java.util.Optional;
import org.bukkit.inventory.ItemStack;

/**
 * One way of showing a subject in a menu: which kind of menu it needs and what
 * lies in which slot.
 *
 * <p>A view reads the recorded state and entity and knows nothing about
 * opening, following the playback or clicks; the menu does that. A new kind of
 * subject is a new view and a line in {@link SubjectViews}.</p>
 */
public interface SubjectView {

    /** The menu this view needs for a state. */
    Shape shape(Optional<SubjectState> state);

    /**
     * What every slot of the menu holds.
     *
     * @param locale the language of the viewer
     * @param entity the entity in the scene, if it is in it
     * @param state the recorded state, if there is one
     * @param size the number of slots of the opened menu
     * @return one entry per slot; empty slots are null
     */
    ItemStack[] layout(Locale locale, Optional<RecordedEntity> entity, Optional<SubjectState> state, int size);
}
