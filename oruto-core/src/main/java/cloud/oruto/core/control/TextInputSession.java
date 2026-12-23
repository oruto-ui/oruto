package cloud.oruto.core.control;

import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;

/// A single writer's IME connection. A focus change invalidates all old transactions.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TextInputSession {
    /// Process-local session identity allocator.
    private static final AtomicLong NEXT = new AtomicLong();
    /// Owner of the document and selection.
    private final TextInput owner;
    /// Active generation.
    private long id = NEXT.incrementAndGet();
    /// Largest operation acknowledged for this session.
    private long acknowledged = -1;

    /// Excludes reentrant transactions while application validation is running.
    private boolean applying;

    /// Creates the initial connection.
    TextInputSession(TextInput owner) {
        this.owner = owner;
    }

    /// Identity required for all subsequent edits.
    public long sessionId() {
        return id;
    }

    /// Rejects retries from a previous connection.
    void restart() {
        id = NEXT.incrementAndGet();
        acknowledged = -1;
    }

    /// Sequence for the next host edit in this connection.
    public long nextSequence() {
        return Math.incrementExact(acknowledged);
    }

    /// Checks session, sequence, then revision before handing off a complete edit.
    public EditApplyResult apply(TextEditTransaction tx) {
        if (tx.sessionId() != id || !owner.isMounted() || owner.isDisabled()) {
            return EditApplyResult.REJECTED_INVALID_SESSION;
        }
        if (tx.opSequence() <= acknowledged) return EditApplyResult.DUPLICATE_IGNORED;
        if (applying || tx.baseEditRevision() != owner.editRevision() || !owner.isSynchronized()) {
            return EditApplyResult.REJECTED_STALE;
        }
        applying = true;
        try {
            owner.apply(tx);
            if (tx.sessionId() == id) acknowledged = tx.opSequence();
            return EditApplyResult.APPLIED;
        } finally {
            applying = false;
        }
    }
}
