package dev.voldechse.replayframework.api.diagnostics;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * What went wrong while recording since this server started and was handled
 * without the caller seeing it: calls that are repeated and packet errors that
 * were confined to the recordings running at that moment.
 *
 * @param leaseRenewalRetries lease renewals that failed and are repeated
 * @param markerWriteRetries marker writes of running recordings that failed and are repeated
 * @param publicationRetries publication attempts that failed and are repeated
 * @param captureFailures packet errors that failed the recordings running at that moment
 * @param last the latest of these incidents, empty when there was none
 */
public record RecordingIncidents(
        long leaseRenewalRetries,
        long markerWriteRetries,
        long publicationRetries,
        long captureFailures,
        Optional<Incident> last) {

    /** Validates that the latest incident is present or explicitly empty. */
    public RecordingIncidents {
        Objects.requireNonNull(last, "last");
    }

    /** The kind of an incident. */
    public enum Kind {
        LEASE_RENEWAL_RETRY,
        MARKER_WRITE_RETRY,
        PUBLICATION_RETRY,
        CAPTURE_FAILURE
    }

    /**
     * One incident.
     *
     * @param at when it happened
     * @param kind what happened
     * @param detail the replay it concerns, when it concerns one, and the class of the cause
     */
    public record Incident(Instant at, Kind kind, String detail) {
        /** Validates the parts of an incident. */
        public Incident {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(detail, "detail");
        }
    }
}
