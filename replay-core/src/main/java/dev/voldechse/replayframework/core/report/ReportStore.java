package dev.voldechse.replayframework.core.report;

import java.net.URI;
import java.util.concurrent.CompletionStage;

/**
 * A store that keeps encrypted reports and hands them to a browser by ID.
 * It never receives a key.
 */
public interface ReportStore extends AutoCloseable {

    /**
     * Uploads a report.
     *
     * @param envelope the encrypted report
     * @return the ID the viewer fetches it by
     */
    CompletionStage<String> upload(byte[] envelope);

    /** Releases connections. */
    @Override
    default void close() {
    }

    /**
     * A store and the viewer that reads from it.
     *
     * @param viewer address of the viewer
     * @param store the store that viewer is configured to read
     */
    record Linked(URI viewer, ReportStore store) {

        /** The link that opens a report, with its key in the fragment, which browsers do not send. */
        public URI link(String id, String key) {
            String base = viewer.toString();
            return URI.create(base + (base.endsWith("/") ? "" : "/") + "report/" + id + "#k=" + key);
        }
    }
}
