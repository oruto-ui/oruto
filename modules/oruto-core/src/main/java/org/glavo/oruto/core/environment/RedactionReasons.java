package org.glavo.oruto.core.environment;

import java.util.ArrayList;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable bitmask set of active {@link RedactionReason} flags.
@NotNullByDefault
public final class RedactionReasons {
    /// Bitmask for {@link RedactionReason#PLACEHOLDER}.
    private static final int MASK_PLACEHOLDER = 1 << RedactionReason.PLACEHOLDER.ordinal();
    /// Bitmask for {@link RedactionReason#PRIVACY}.
    private static final int MASK_PRIVACY = 1 << RedactionReason.PRIVACY.ordinal();

    /// No redaction active.
    public static final RedactionReasons NONE = new RedactionReasons(0);
    /// Singleton set containing only {@link RedactionReason#PLACEHOLDER}.
    public static final RedactionReasons PLACEHOLDER = new RedactionReasons(MASK_PLACEHOLDER);
    /// Singleton set containing only {@link RedactionReason#PRIVACY}.
    public static final RedactionReasons PRIVACY = new RedactionReasons(MASK_PRIVACY);
    /// Set containing both {@link RedactionReason#PLACEHOLDER} and {@link RedactionReason#PRIVACY}.
    private static final RedactionReasons ALL = new RedactionReasons(MASK_PLACEHOLDER | MASK_PRIVACY);

    /// Underlying ordinal bitmask.
    private final int mask;

    /// Wraps a canonical bitmask.
    private RedactionReasons(int mask) {
        this.mask = mask;
    }

    /// Returns the canonical flyweight for a bitmask.
    private static RedactionReasons fromMask(int mask) {
        if (mask == 0) return NONE;
        if (mask == MASK_PLACEHOLDER) return PLACEHOLDER;
        if (mask == MASK_PRIVACY) return PRIVACY;
        return ALL;
    }

    /// Creates an immutable set containing all supplied reasons.
    public static RedactionReasons of(RedactionReason... reasons) {
        Objects.requireNonNull(reasons, "reasons");
        int mask = 0;
        for (var reason : reasons) {
            mask |= 1 << Objects.requireNonNull(reason, "reason").ordinal();
        }
        return fromMask(mask);
    }

    /// Reports whether {@code reason} is active in this set.
    public boolean contains(RedactionReason reason) {
        Objects.requireNonNull(reason, "reason");
        return (mask & (1 << reason.ordinal())) != 0;
    }

    /// Returns a set containing all current reasons plus {@code reason}.
    public RedactionReasons with(RedactionReason reason) {
        Objects.requireNonNull(reason, "reason");
        return fromMask(mask | (1 << reason.ordinal()));
    }

    /// Returns a set containing all current reasons except {@code reason}.
    public RedactionReasons without(RedactionReason reason) {
        Objects.requireNonNull(reason, "reason");
        return fromMask(mask & ~(1 << reason.ordinal()));
    }

    /// Returns the union of this set and {@code other}.
    public RedactionReasons union(RedactionReasons other) {
        Objects.requireNonNull(other, "other");
        return fromMask(mask | other.mask);
    }

    /// Reports whether no redaction reasons are active.
    public boolean isEmpty() {
        return mask == 0;
    }

    /// Compares active redaction bitmasks.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof RedactionReasons that && mask == that.mask;
    }

    /// Returns the underlying bitmask hash.
    @Override
    public int hashCode() {
        return mask;
    }

    /// Formats the active reasons as a compact list.
    @Override
    public String toString() {
        if (mask == 0) return "RedactionReasons[]";
        var names = new ArrayList<String>(2);
        for (var reason : RedactionReason.values()) {
            if ((mask & (1 << reason.ordinal())) != 0) names.add(reason.name());
        }
        return "RedactionReasons" + names;
    }
}
