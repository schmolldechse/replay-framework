package dev.voldechse.replayframework.database.postgresql.entity;

import java.time.Instant;
import java.util.UUID;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Immutable persistence row for one metadata change, with the state it
 * replaced.
 *
 * <p>The state a change left is on the row of the next one, or on
 * {@code ReplayEntity} when it is the current one. Rows start at revision one
 * and are inserted, never updated.</p>
 */
@Entity
@Table(name = "metadata_revision")
@IdClass(MetadataRevisionEntity.Key.class)
public class MetadataRevisionEntity {

    /** The replay and the number of the revision within it. */
    public record Key(UUID replayId, long revision) {
    }

    @Id
    @Column(name = "replay_id", nullable = false)
    private UUID replayId;

    @Id
    @Column(name = "revision", nullable = false)
    private long revision;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Native PostgreSQL enum describing the persisted mutation operation. */
    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(
            name = "operation",
            nullable = false,
            columnDefinition = "replay_metadata_revision_operation")
    private MetadataRevisionOperation operation;

    /** The replaced title, description and custom values. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "previous", nullable = false, columnDefinition = "jsonb")
    private Document previous;

    protected MetadataRevisionEntity() {
        // Required by Hibernate; repositories create append-only rows explicitly.
    }

    /** Creates an empty append-only entity for the internal repository boundary. */
    public static MetadataRevisionEntity newInstance() {
        return new MetadataRevisionEntity();
    }

    public UUID getReplayId() {
        return replayId;
    }

    public void setReplayId(UUID replayId) {
        this.replayId = replayId;
    }

    public long getRevision() {
        return revision;
    }

    public void setRevision(long revision) {
        this.revision = revision;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public MetadataRevisionOperation getOperation() {
        return operation;
    }

    public void setOperation(MetadataRevisionOperation operation) {
        this.operation = operation;
    }

    public Document getPrevious() {
        return previous;
    }

    public void setPrevious(Document previous) {
        this.previous = previous;
    }
}
