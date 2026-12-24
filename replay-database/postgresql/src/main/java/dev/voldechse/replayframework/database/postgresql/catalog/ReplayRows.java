package dev.voldechse.replayframework.database.postgresql.catalog;

import dev.voldechse.replayframework.core.port.ReplayRepository.ReplayRow;
import dev.voldechse.replayframework.database.postgresql.schema.tables.records.ReplayRecord;
import java.util.Optional;

/** Makes the read model of the core from a row of the table {@code replay}. */
final class ReplayRows {

    private ReplayRows() {
    }

    static ReplayRow read(ReplayRecord row) {
        return new ReplayRow(
                row.getId(),
                row.getTitle(),
                row.getDescription(),
                row.getStatus(),
                Optional.ofNullable(row.getCompletionReason()),
                Optional.ofNullable(row.getFailureCode()),
                Optional.ofNullable(row.getFailureDescription()),
                row.getAdapterId(),
                row.getProtocolVersion(),
                row.getFormatVersion(),
                row.getPayloadVersion(),
                Optional.ofNullable(row.getStoreId()),
                row.getDurationNanos(),
                row.getTotalBytes(),
                row.getPacketCount(),
                row.getSegmentCount(),
                row.getCheckpointCount(),
                Optional.ofNullable(row.getManifestSha256()),
                row.getCreatedAt(),
                Optional.ofNullable(row.getStartedAt()),
                Optional.ofNullable(row.getCompletedAt()),
                row.getMetadata(),
                row.getMetadataRevision());
    }
}
