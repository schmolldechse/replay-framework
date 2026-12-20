package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.CaptureTarget;
import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.Optional;
import net.kyori.adventure.key.Key;

/**
 * Maps typed capture targets to the draft of the track that receives them and
 * derives the frame world from the target. The mapping is exhaustive over the
 * sealed target variants; there is no mutable route that can override another
 * destination.
 */
final class TrackKeys {

    private TrackKeys() {
    }

    /**
     * The draft of the track a packet target belongs to.
     *
     * @param context the packet context
     * @param frameWorld the frame world derived by {@link #frameWorld(CaptureContext)}
     */
    static TrackDraft draft(CaptureContext context, Optional<String> frameWorld) {
        return switch (context.target()) {
            case CaptureTarget.GlobalScene ignored -> new TrackDraft.Global();
            case CaptureTarget.WorldScene ignored -> scene(frameWorld);
            case CaptureTarget.SubjectState state -> subject(state.subject());
            case CaptureTarget.BlockState ignored -> blockState(frameWorld.orElseThrow(
                    () -> new IllegalArgumentException("block state frame has no world")));
            case CaptureTarget.SubjectPresence presence -> subject(presence.subject());
        };
    }

    /** The scene track draft of a frame world; the global track when no world is present. */
    static TrackDraft scene(Optional<String> frameWorld) {
        return frameWorld.<TrackDraft>map(TrackDraft.World::new).orElseGet(TrackDraft.Global::new);
    }

    /** The subject state track draft of a concrete capture subject. */
    static TrackDraft.Subject subject(CaptureSubject captured) {
        TrackSubject subject = captured.subject();
        SubjectSpec spec = switch (subject.kind()) {
            case PLAYER -> SubjectSpec.player(subject, captured.label());
            case ENTITY -> SubjectSpec.entity(
                    subject,
                    captured.type().orElseThrow(() -> new IllegalArgumentException(
                            "entity subject " + subject.id() + " has no entity type")),
                    captured.label());
        };
        return new TrackDraft.Subject(spec);
    }

    /** The subject state track draft of a subject identity with empty display metadata. */
    static TrackDraft.Subject subject(TrackSubject subject) {
        SubjectSpec spec = switch (subject.kind()) {
            case PLAYER -> SubjectSpec.player(subject, "");
            case ENTITY -> SubjectSpec.entity(subject, "minecraft:unknown", "");
        };
        return new TrackDraft.Subject(spec);
    }

    /** The block state track draft of a world. */
    static TrackDraft blockState(String world) {
        return new TrackDraft.BlockState(world);
    }

    /**
     * The world a playback client must be in to apply a packet. Global scene
     * and subject state frames concern no world; block state frames belong to
     * the block's world.
     */
    static Optional<String> frameWorld(CaptureContext context) {
        return switch (context.target()) {
            case CaptureTarget.GlobalScene ignored -> Optional.empty();
            case CaptureTarget.WorldScene ignored -> context.world().map(Key::asString);
            case CaptureTarget.SubjectState ignored -> Optional.empty();
            case CaptureTarget.BlockState ignored -> context.world().map(Key::asString);
            case CaptureTarget.SubjectPresence ignored -> Optional.empty();
        };
    }
}
