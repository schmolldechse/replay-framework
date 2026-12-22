package dev.voldechse.replayframework.database.postgresql.repository;

import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import com.google.inject.Inject;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import dev.voldechse.replayframework.database.postgresql.HibernateSessionFactory;
import dev.voldechse.replayframework.database.postgresql.entity.MetadataRevisionEntity;
import dev.voldechse.replayframework.database.postgresql.entity.ReplayEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.hibernate.LockMode;
import org.hibernate.Session;

/** Hibernate implementation of the internal metadata persistence port. */
public final class HibernateMetadataRepository implements MetadataRepository {
    private final HibernateSessionFactory sessionFactory;

    /** Creates a repository backed by the shared transaction boundary. */
    @Inject
    public HibernateMetadataRepository(HibernateSessionFactory sessionFactory) {
        this.sessionFactory = Objects.requireNonNull(sessionFactory, "sessionFactory");
    }

    @Override
    public Optional<MetadataSnapshot> current(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        return sessionFactory.inTransaction(session -> Optional.ofNullable(
                session.find(ReplayEntity.class, replayId.value())).map(entity -> toCurrent(entity, replayId)));
    }

    @Override
    public List<MetadataRevisionRow> history(ReplayId replayId, OptionalLong before, int limit) {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(before, "before");
        if (limit < 1) {
            throw new IllegalArgumentException("limit must be positive");
        }
        return sessionFactory.inTransaction(session -> {
            ReplayEntity replay = session.find(ReplayEntity.class, replayId.value());
            if (replay == null) {
                throw new ReplayNotFoundException(replayId);
            }
            long current = replay.getMetadataRevision();
            long newest = Math.min(current, before.orElse(Long.MAX_VALUE) - 1);
            long oldest = Math.max(0, newest - limit + 1);
            // The state of a revision is on the change after it.
            Map<Long, MetadataRevisionEntity> changes = changes(session, replayId, oldest, newest + 1);
            List<MetadataRevisionRow> rows = new ArrayList<>();
            for (long revision = newest; revision >= oldest; revision--) {
                MetadataSnapshot state = revision == current
                        ? toCurrent(replay, replayId)
                        : replacedBy(changes.get(revision + 1), replayId, revision);
                rows.add(revision == 0
                        ? new MetadataRevisionRow(
                                0, replay.getCreatedAt(), MetadataRevisionOperation.RECORDED, state)
                        : new MetadataRevisionRow(
                                revision,
                                present(changes.get(revision), replayId, revision).getCreatedAt(),
                                changes.get(revision).getOperation(),
                                state));
            }
            return List.copyOf(rows);
        });
    }

    private static Map<Long, MetadataRevisionEntity> changes(
            Session session, ReplayId replayId, long from, long to) {
        return session.createQuery(
                        "from MetadataRevisionEntity m where m.replayId = :replayId"
                                + " and m.revision between :from and :to",
                        MetadataRevisionEntity.class)
                .setParameter("replayId", replayId.value())
                .setParameter("from", from)
                .setParameter("to", to)
                .getResultList().stream()
                .collect(Collectors.toMap(MetadataRevisionEntity::getRevision, Function.identity()));
    }

    @Override
    public MetadataSnapshot apply(MetadataWrite command) {
        Objects.requireNonNull(command, "command");
        return sessionFactory.inTransaction(session -> {
            ReplayEntity replay = locked(session, command.replayId());
            MetadataSnapshot current = toCurrent(replay, command.replayId());
            MetadataSnapshot next = command.applyTo(current);
            if (next == current) {
                return current;
            }
            replay.setTitle(next.title());
            replay.setDescription(next.description());
            replay.setMetadata(next.values());
            replay.setMetadataRevision(next.revision());

            MetadataRevisionEntity change = MetadataRevisionEntity.newInstance();
            change.setReplayId(command.replayId().value());
            change.setRevision(next.revision());
            change.setCreatedAt(command.committedAt());
            change.setOperation(command.operation());
            change.setPrevious(Document.builder()
                    .put("title", current.title())
                    .put("description", current.description())
                    .put("values", current.values())
                    .build());
            session.persist(change);
            session.flush();
            return next;
        });
    }

    @Override
    public void record(ReplayId replayId, UnaryOperator<Document> change) {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(change, "change");
        sessionFactory.inTransaction(session -> {
            ReplayEntity replay = locked(session, replayId);
            switch (replay.getStatus()) {
                case INITIALIZING, RECORDING, FINALIZING -> {
                    Document values = change.apply(replay.getMetadata());
                    if (!values.equals(replay.getMetadata())) {
                        replay.setMetadata(values);
                    }
                }
                case AVAILABLE, FAILED, DELETING ->
                        throw new ReplayStateException(replayId, RecordingStatus.RECORDING);
            }
            return null;
        });
    }

    /** The replay row, held until the transaction ends. */
    private static ReplayEntity locked(Session session, ReplayId replayId) {
        ReplayEntity replay = session.find(ReplayEntity.class, replayId.value(), LockMode.PESSIMISTIC_WRITE);
        if (replay == null) {
            throw new ReplayNotFoundException(replayId);
        }
        return replay;
    }

    private static MetadataSnapshot toCurrent(ReplayEntity entity, ReplayId replayId) {
        return new MetadataSnapshot(
                replayId,
                entity.getTitle(),
                entity.getDescription(),
                entity.getMetadataRevision(),
                entity.getMetadata());
    }

    /** The state a change replaced, which is what the revision before it left. */
    private static MetadataSnapshot replacedBy(
            MetadataRevisionEntity change, ReplayId replayId, long revision) {
        Document previous = present(change, replayId, revision + 1).getPrevious();
        if (previous == null
                || !(previous.node("title").orElse(null) instanceof StringNode title)
                || !(previous.node("description").orElse(null) instanceof StringNode description)
                || !(previous.node("values").orElse(null) instanceof Document values)) {
            throw new IllegalStateException(
                    "metadata revision " + (revision + 1) + " of replay " + replayId + " holds no valid state");
        }
        return new MetadataSnapshot(replayId, title.value(), description.value(), revision, values);
    }

    private static MetadataRevisionEntity present(
            MetadataRevisionEntity change, ReplayId replayId, long revision) {
        if (change == null) {
            throw new IllegalStateException(
                    "metadata revision " + revision + " of replay " + replayId + " is missing");
        }
        return change;
    }
}
