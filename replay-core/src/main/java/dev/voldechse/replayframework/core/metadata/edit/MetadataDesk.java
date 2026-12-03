package dev.voldechse.replayframework.core.metadata.edit;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevisionOperation;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataFieldChange;
import dev.voldechse.replayframework.api.metadata.editor.MetadataProposal;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.MetadataRepository;
import java.io.IOException;
import java.io.StringReader;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.LongSupplier;

/**
 * What one editor session works on: the metadata of a replay, the open
 * proposal and what became of earlier ones. Custom values travel as JSON
 * text, so a browser does not round large numbers.
 *
 * <p>Thread safe. Futures are never completed while the desk is locked.</p>
 */
final class MetadataDesk {

    /** Revisions of one page of the history, unless they are large. */
    static final int HISTORY_PAGE = 50;
    /** Characters of values after which a page of the history ends early. */
    private static final int HISTORY_CHARACTERS = 1024 * 1024;
    private static final int REMEMBERED_OUTCOMES = 16;
    private static final long NOTICE_PAUSE_NANOS = Duration.ofSeconds(10).toNanos();
    /** Without letters and digits that look alike. */
    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 8;

    enum Kind {
        STRING, NUMBER, BOOLEAN, ENUM, JSON
    }

    enum Outcome {
        APPLIED, DISCARDED, REPLACED, CONFLICT, FAILED
    }

    record Field(String key, Kind kind, List<String> options, Optional<String> json) {
    }

    record View(ReplayId replayId, String title, String description, long revision, List<Field> fields) {
    }

    record Revision(
            long revision,
            Instant timestamp,
            MetadataRevisionOperation operation,
            String title,
            String description,
            Map<String, String> values,
            List<String> unreadable) {
    }

    record History(List<Revision> revisions, OptionalLong next) {
    }

    /** What a browser wants changed. Values are JSON text. */
    record Draft(
            long revision,
            Optional<String> title,
            Optional<String> description,
            Map<String, String> set,
            Set<String> remove) {
    }

    /** What became of a proposal; the revision only when it was applied. */
    record Resolution(Outcome outcome, OptionalLong revision) {

        static Resolution of(Outcome outcome) {
            return new Resolution(outcome, OptionalLong.empty());
        }
    }

    private record Pending(MetadataProposal proposal, MetadataMutation mutation) {
    }

    private final ReplayId replayId;
    private final ReplayMetadataService metadata;
    private final MetadataRepository repository;
    private final MetadataRegistry registry;
    private final Runnable proposed;
    private final LongSupplier nanos;
    private final SecureRandom random = new SecureRandom();

    // Guarded by this.
    private final Map<String, List<CompletableFuture<Resolution>>> unresolved = new HashMap<>();
    private final Map<String, Resolution> resolved = new LinkedHashMap<>();
    private Pending pending;
    private Long noticed;
    private boolean closed;

    MetadataDesk(
            ReplayId replayId,
            ReplayMetadataService metadata,
            MetadataRepository repository,
            MetadataRegistry registry,
            Runnable proposed,
            LongSupplier nanos) {
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.metadata = Objects.requireNonNull(metadata, "metadata");
        this.repository = Objects.requireNonNull(repository, "repository");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.proposed = Objects.requireNonNull(proposed, "proposed");
        this.nanos = Objects.requireNonNull(nanos, "nanos");
    }

    CompletionStage<View> view() {
        return current().thenApply(snapshot -> {
            List<Field> fields = new ArrayList<>();
            for (ReplayMetadataKey<?> key : registry.keys()) {
                JsonElement value = snapshot.values().get(key.key().asString());
                Kind kind = kind(key);
                fields.add(new Field(
                        key.key().asString(),
                        kind,
                        kind == Kind.ENUM ? options(key) : List.of(),
                        Optional.ofNullable(value).map(stored -> normalize(key, stored).toString())));
            }
            return new View(
                    replayId, snapshot.title(), snapshot.description(), snapshot.revision(), List.copyOf(fields));
        });
    }

    /** Revisions below {@code before}, newest first. */
    CompletionStage<History> history(OptionalLong before) {
        return repository.history(replayId).thenApply(rows -> {
            List<Revision> page = new ArrayList<>();
            long characters = 0;
            for (int index = rows.size() - 1; index >= 0; index--) {
                MetadataRepository.MetadataRevisionRow row = rows.get(index);
                if (before.isPresent() && row.revision() >= before.getAsLong()) {
                    continue;
                }
                if (page.size() == HISTORY_PAGE || characters >= HISTORY_CHARACTERS) {
                    return new History(List.copyOf(page), OptionalLong.of(page.getLast().revision()));
                }
                Revision revision = revision(row);
                characters += revision.description().length()
                        + revision.values().values().stream().mapToLong(String::length).sum();
                page.add(revision);
            }
            return new History(List.copyOf(page), OptionalLong.empty());
        });
    }

    /** Checks a draft and holds it as the open proposal, in place of an earlier one. */
    CompletionStage<MetadataProposal> propose(Draft draft) {
        Objects.requireNonNull(draft, "draft");
        return current().thenApply(snapshot -> {
            if (snapshot.revision() != draft.revision()) {
                throw new IllegalStateException("the metadata changed since it was read; load it again");
            }
            return hold(snapshot, draft);
        });
    }

    synchronized Optional<MetadataProposal> proposal(String code) {
        return Optional.ofNullable(matching(code)).map(Pending::proposal);
    }

    /** Writes the open proposal; its code is used up, whatever comes of it. */
    CompletionStage<ReplayMetadata> apply(String code) {
        Pending taken;
        synchronized (this) {
            taken = matching(code);
            if (taken == null) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("no open proposal has this code"));
            }
            pending = null;
        }
        String used = taken.proposal().code();
        CompletionStage<ReplayMetadata> writing;
        try {
            writing = metadata.apply(taken.mutation());
        } catch (RuntimeException failure) {
            writing = CompletableFuture.failedFuture(failure);
        }
        CompletableFuture<ReplayMetadata> applied = new CompletableFuture<>();
        writing.whenComplete((written, failure) -> {
            if (failure == null) {
                resolve(used, new Resolution(Outcome.APPLIED, OptionalLong.of(written.revision())));
                applied.complete(written);
                return;
            }
            Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                    ? failure.getCause()
                    : failure;
            if (cause instanceof MetadataRepository.MetadataRevisionConflictException) {
                resolve(used, Resolution.of(Outcome.CONFLICT));
                applied.completeExceptionally(
                        new IllegalStateException("the metadata changed meanwhile; nothing was written"));
            } else {
                resolve(used, Resolution.of(Outcome.FAILED));
                applied.completeExceptionally(cause);
            }
        });
        return applied;
    }

    boolean discard(String code) {
        String dropped;
        synchronized (this) {
            Pending found = matching(code);
            if (found == null) {
                return false;
            }
            pending = null;
            dropped = found.proposal().code();
        }
        resolve(dropped, Resolution.of(Outcome.DISCARDED));
        return true;
    }

    /** What becomes of a proposal; answers once that is known. */
    synchronized CompletionStage<Resolution> outcome(String code) {
        String wanted = canonical(code);
        Resolution known = resolved.get(wanted);
        if (known != null) {
            return CompletableFuture.completedFuture(known);
        }
        List<CompletableFuture<Resolution>> waiting = unresolved.get(wanted);
        if (waiting == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("unknown code"));
        }
        CompletableFuture<Resolution> answer = new CompletableFuture<>();
        waiting.add(answer);
        return answer;
    }

    /** Voids every code. Nobody is answered: the session is over. */
    synchronized void close() {
        closed = true;
        pending = null;
        unresolved.clear();
        resolved.clear();
    }

    private MetadataProposal hold(MetadataRepository.MetadataSnapshot snapshot, Draft draft) {
        MetadataMutation.Builder mutation = MetadataMutation.builder(replayId)
                .expectedRevision(snapshot.revision());
        List<MetadataFieldChange> changes = new ArrayList<>();
        draft.title().filter(title -> !title.equals(snapshot.title())).ifPresent(title -> {
            mutation.title(title);
            changes.add(change("title", snapshot.title(), title));
        });
        draft.description().filter(text -> !text.equals(snapshot.description())).ifPresent(text -> {
            mutation.description(text);
            changes.add(change("description", snapshot.description(), text));
        });
        TreeSet<String> names = new TreeSet<>(draft.set().keySet());
        names.addAll(draft.remove());
        for (String name : names) {
            ReplayMetadataKey<?> key = registered(name);
            Optional<String> before = Optional.ofNullable(snapshot.values().get(name))
                    .map(stored -> normalize(key, stored).toString());
            String text = draft.set().get(name);
            if (text != null && draft.remove().contains(name)) {
                throw new IllegalArgumentException(name + " cannot be set and removed at once");
            }
            if (text == null) {
                if (before.isPresent()) {
                    mutation.remove(key);
                    changes.add(new MetadataFieldChange(name, before, Optional.empty()));
                }
                continue;
            }
            Object value = decode(key, parse(name, text));
            // What the codec made of the text is what gets written, so it is what gets confirmed.
            String after = encode(key, value).toString();
            if (!before.equals(Optional.of(after))) {
                put(mutation, key, value);
                changes.add(new MetadataFieldChange(name, before, Optional.of(after)));
            }
        }
        if (changes.isEmpty()) {
            throw new IllegalArgumentException("nothing would change");
        }
        MetadataProposal proposal;
        String replaced;
        boolean announce;
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("the editor is closed");
            }
            proposal = new MetadataProposal(newCode(), snapshot.revision(), changes);
            replaced = pending == null ? null : pending.proposal().code();
            pending = new Pending(proposal, mutation.build());
            unresolved.put(proposal.code(), new ArrayList<>());
            long now = nanos.getAsLong();
            announce = noticed == null || now - noticed >= NOTICE_PAUSE_NANOS;
            if (announce) {
                noticed = now;
            }
        }
        if (replaced != null) {
            resolve(replaced, Resolution.of(Outcome.REPLACED));
        }
        if (announce) {
            proposed.run();
        }
        return proposal;
    }

    private void resolve(String code, Resolution resolution) {
        List<CompletableFuture<Resolution>> waiting;
        synchronized (this) {
            waiting = unresolved.remove(code);
            if (waiting == null) {
                return;
            }
            resolved.put(code, resolution);
            if (resolved.size() > REMEMBERED_OUTCOMES) {
                resolved.remove(resolved.keySet().iterator().next());
            }
        }
        waiting.forEach(answer -> answer.complete(resolution));
    }

    private Pending matching(String code) {
        return pending != null && pending.proposal().code().equals(canonical(code)) ? pending : null;
    }

    private String newCode() {
        StringBuilder code = new StringBuilder(CODE_LENGTH);
        for (int index = 0; index < CODE_LENGTH; index++) {
            code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    /** The current metadata, refused when this server cannot read all of it. */
    private CompletionStage<MetadataRepository.MetadataSnapshot> current() {
        return repository.current(replayId).thenApply(found -> {
            MetadataRepository.MetadataSnapshot snapshot = found.orElseThrow(
                    () -> new IllegalArgumentException("there is no replay " + replayId.value()));
            List<String> unknown = snapshot.values().keySet().stream()
                    .filter(name -> find(name).isEmpty())
                    .sorted()
                    .toList();
            if (!unknown.isEmpty()) {
                throw new IllegalStateException("the metadata cannot be edited here, because these keys"
                        + " are not registered on this server: " + String.join(", ", unknown));
            }
            return snapshot;
        });
    }

    private Revision revision(MetadataRepository.MetadataRevisionRow row) {
        Map<String, String> values = new TreeMap<>();
        List<String> unreadable = new ArrayList<>();
        row.snapshot().values().entrySet().forEach(entry -> {
            try {
                values.put(entry.getKey(),
                        normalize(registered(entry.getKey()), entry.getValue()).toString());
            } catch (IllegalArgumentException failure) {
                unreadable.add(entry.getKey());
            }
        });
        unreadable.sort(null);
        return new Revision(
                row.revision(),
                row.timestamp(),
                row.operation(),
                row.snapshot().title(),
                row.snapshot().description(),
                values,
                List.copyOf(unreadable));
    }

    private Optional<ReplayMetadataKey<?>> find(String name) {
        return registry.keys().stream()
                .filter(key -> key.key().asString().equals(name))
                .findFirst();
    }

    private ReplayMetadataKey<?> registered(String name) {
        return find(name).orElseThrow(
                () -> new IllegalArgumentException("not a registered metadata key: " + name));
    }

    private static String canonical(String code) {
        return code.toUpperCase(Locale.ROOT);
    }

    private static MetadataFieldChange change(String field, String before, String after) {
        return new MetadataFieldChange(field, Optional.of(before), Optional.of(after));
    }

    private static Kind kind(ReplayMetadataKey<?> key) {
        Class<?> type = key.type().getRawType();
        if (type == String.class) {
            return Kind.STRING;
        }
        if (type == Boolean.class || type == boolean.class) {
            return Kind.BOOLEAN;
        }
        if (Number.class.isAssignableFrom(type) || type.isPrimitive() && type != char.class) {
            return Kind.NUMBER;
        }
        return type.isEnum() ? Kind.ENUM : Kind.JSON;
    }

    /** The constants of an enumeration, each as the JSON text its codec writes. */
    private static List<String> options(ReplayMetadataKey<?> key) {
        List<String> options = new ArrayList<>();
        for (Object constant : key.type().getRawType().getEnumConstants()) {
            options.add(encode(key, constant).toString());
        }
        return List.copyOf(options);
    }

    private static JsonElement parse(String name, String text) {
        try {
            JsonReader reader = new JsonReader(new StringReader(text));
            reader.setStrictness(Strictness.STRICT);
            JsonElement value = JsonParser.parseReader(reader);
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException(name + " is not one JSON value");
            }
            return value;
        } catch (IOException | JsonParseException exception) {
            throw new IllegalArgumentException(name + " is not valid JSON", exception);
        }
    }

    private static JsonElement normalize(ReplayMetadataKey<?> key, JsonElement stored) {
        return encode(key, decode(key, stored));
    }

    private static Object decode(ReplayMetadataKey<?> key, JsonElement json) {
        Object value;
        try {
            value = key.codec().fromJsonTree(json);
        } catch (RuntimeException exception) {
            throw invalid(key, exception);
        }
        if (value == null) {
            throw invalid(key, null);
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private static JsonElement encode(ReplayMetadataKey<?> key, Object value) {
        JsonElement json;
        try {
            json = ((TypeAdapter<Object>) key.codec()).toJsonTree(value);
        } catch (RuntimeException exception) {
            throw invalid(key, exception);
        }
        if (json == null || json.isJsonNull()) {
            throw invalid(key, null);
        }
        return json;
    }

    @SuppressWarnings("unchecked")
    private static <T> void put(MetadataMutation.Builder mutation, ReplayMetadataKey<T> key, Object value) {
        mutation.put(key, (T) value);
    }

    private static IllegalArgumentException invalid(ReplayMetadataKey<?> key, Throwable cause) {
        return new IllegalArgumentException("not a valid value for " + key.key().asString(), cause);
    }
}
