package dev.voldechse.replayframework.core.artifact;

import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * One configured store and what it said when it was last asked for its
 * identity.
 *
 * <p>An answer is true for the moment it was given: another server may put the
 * first replay into an unused store, and any store can go away or come back.
 * Whoever uses the store asks it. A list may take an answer that is a few
 * seconds old.</p>
 */
final class StoreContact {
    /** How long an answer is good enough for a list, and how long a question may be out. */
    static final Duration ANSWER_VALID = Duration.ofSeconds(10);

    private final String name;
    private final ReplayStorage storage;
    private final LongSupplier nanoTime;
    /** The last answer, also a failure; empty as long as there was none. */
    private volatile Optional<Answer> last = Optional.empty();
    /** The question that is out for the lists; there is one at a time. Guarded by this. */
    private Optional<Question> pending = Optional.empty();

    StoreContact(String name, ReplayStorage storage, LongSupplier nanoTime) {
        this.name = Objects.requireNonNull(name, "name");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
    }

    String name() {
        return name;
    }

    ReplayStorage storage() {
        return storage;
    }

    /** Asks the store on the calling thread, however long it takes. */
    Optional<StoreId> ask() throws IOException {
        return answered(storage::identity);
    }

    /** Asks the store and gives it an identity if it has none. */
    StoreId establish() throws IOException {
        return answered(() -> Optional.of(storage.establishIdentity())).orElseThrow();
    }

    /**
     * An answer that is recent enough for a list. Without one, the store is
     * asked in the background, or the question that is out already is shared.
     */
    CompletableFuture<Answer> recent() {
        return answerUnless(this::isRecent);
    }

    /**
     * An answer from now, in the background. Only a store that failed a few
     * seconds ago is not asked again: a silent one would delay every list.
     */
    CompletableFuture<Answer> current() {
        return answerUnless(answer -> isRecent(answer) && answer.failure().isPresent());
    }

    private boolean isRecent(Answer answer) {
        return nanoTime.getAsLong() - answer.givenAt() < ANSWER_VALID.toNanos();
    }

    private synchronized CompletableFuture<Answer> answerUnless(Predicate<Answer> goodEnough) {
        if (isOverdue()) {
            // Silence is an answer too; what the store says in the end still counts.
            return CompletableFuture.completedFuture(new Answer(last.flatMap(Answer::identity),
                    Optional.of(new IOException("store " + name + " has not answered for "
                            + ANSWER_VALID.toSeconds() + " s")), nanoTime.getAsLong()));
        }
        if (pending.isPresent()) {
            return pending.get().answer();
        }
        Optional<Answer> before = last.filter(goodEnough);
        if (before.isPresent()) {
            return CompletableFuture.completedFuture(before.get());
        }
        CompletableFuture<Answer> answer = new CompletableFuture<>();
        Thread thread = Thread.ofVirtual().name("replay-store-" + name).unstarted(() -> answer.complete(askNow()));
        pending = Optional.of(new Question(thread, answer, nanoTime.getAsLong()));
        thread.start();
        return answer;
    }

    private Answer askNow() {
        Answer answer;
        try {
            ask();
            answer = last.orElseThrow();
        } catch (Throwable failure) {
            answer = failed(failure);
        }
        synchronized (this) {
            pending = Optional.empty();
        }
        return answer;
    }

    /** Whether the store carried the identity when it last answered. */
    boolean carried(StoreId identity) {
        return last.flatMap(Answer::identity).filter(identity::equals).isPresent();
    }

    /** Whether the store carries the identity and answered the last question. */
    boolean holds(StoreId identity) {
        return reachable() && carried(identity);
    }

    /** Whether the store answered the last question; not while it was never asked or keeps silent. */
    boolean reachable() {
        return last.filter(answer -> answer.failure().isEmpty()).isPresent() && !isOverdue();
    }

    private synchronized boolean isOverdue() {
        return pending.filter(question ->
                nanoTime.getAsLong() - question.askedAt() >= ANSWER_VALID.toNanos()).isPresent();
    }

    /** Ends the question that is out, so closing the storage does not wait for a silent server. */
    void close() throws IOException {
        synchronized (this) {
            pending.ifPresent(question -> question.thread().interrupt());
        }
        storage.close();
    }

    private Optional<StoreId> answered(Contact contact) throws IOException {
        try {
            Optional<StoreId> identity = contact.run();
            last = Optional.of(new Answer(identity, Optional.empty(), nanoTime.getAsLong()));
            return identity;
        } catch (InterruptedIOException interrupted) {
            // Says something about the caller and nothing about the store.
            throw interrupted;
        } catch (IOException | RuntimeException failure) {
            failed(failure);
            throw failure;
        }
    }

    /** A store that is away keeps the identity it had: that is where its replays are. */
    private Answer failed(Throwable failure) {
        Answer answer = new Answer(
                last.flatMap(Answer::identity), Optional.of(failure), nanoTime.getAsLong());
        last = Optional.of(answer);
        return answer;
    }

    /**
     * What a store said.
     *
     * @param identity the identity it carries; empty when it was never used
     * @param failure why it did not answer; the identity is then the one it had before
     * @param givenAt when, by the clock of the contact
     */
    record Answer(Optional<StoreId> identity, Optional<Throwable> failure, long givenAt) {
    }

    private record Question(Thread thread, CompletableFuture<Answer> answer, long askedAt) {
    }

    @FunctionalInterface
    private interface Contact {
        Optional<StoreId> run() throws IOException;
    }
}
