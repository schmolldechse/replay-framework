package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import java.util.Optional;
import java.util.function.Function;

/**
 * A kind of track that only the tests have: notes somebody takes during a
 * recording. It belongs to an optional feature and its frames are no packets.
 * What works with it works with any track type added later, because no code
 * of the framework knows it.
 *
 * @param id the identifier of the track
 * @param author who took the notes
 */
public record NoteTrack(TrackId id, String author) implements TrackSpec {

    /** The feature the track belongs to. */
    public static final String FEATURE = "notes";

    /** The type of these tracks. */
    public static final TrackType<NoteTrack> TYPE = new TrackType<>(
            "test:notes", NoteTrack.class,
            RecordCodec.builder(NoteTrack.class).codec(TrackId.class, TrackId.CODEC).build(),
            TrackType.Content.OWN, Optional.of(FEATURE));

    @Override
    public TrackType<NoteTrack> type() {
        return TYPE;
    }

    @Override
    public TrackKey key() {
        return new TrackKey(TYPE, author);
    }

    @Override
    public String displayName() {
        return "Notes of " + author;
    }

    /** Where the notes of one author go. */
    public record Target(String author) implements TrackTarget {
        @Override
        public TrackKey key() {
            return new TrackKey(TYPE, author);
        }

        @Override
        public TrackSpec describe(TrackId id, Function<String, WorldDimension> dimensions) {
            return new NoteTrack(id, author);
        }
    }
}
