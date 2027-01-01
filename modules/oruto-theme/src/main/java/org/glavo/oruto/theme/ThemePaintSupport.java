package org.glavo.oruto.theme;

import java.util.IdentityHashMap;
import java.util.Objects;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared paint-invalidation and sparse per-part reference-counting helpers for theme indications.
@NotNullByDefault
public final class ThemePaintSupport {
    /// Static helper holder only.
    private ThemePaintSupport() {}

    /// Invalidates paint immediately in interactive phases or defers until after commit.
    public static void markPaintDirty(Widget owner) {
        Objects.requireNonNull(owner, "owner");
        if (!owner.isMounted()) return;
        var phase = owner.runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            owner.markDirty(DirtyDomain.PAINT);
        } else {
            var guard = owner.mountGuard();
            owner.runtime().scheduleAfterCommit(() -> {
                if (guard.isAlive()) owner.markDirty(DirtyDomain.PAINT);
            });
        }
    }

    /// Adjusts a sparse part counter map, allocating only when positive and removing entries reaching zero.
    public static @Nullable IdentityHashMap<@Nullable PartId, Integer> adjustPartCount(
            @Nullable IdentityHashMap<@Nullable PartId, Integer> map,
            @Nullable PartId part,
            int delta
    ) {
        if (delta > 0) {
            if (map == null) map = new IdentityHashMap<>(2);
            map.put(part, map.getOrDefault(part, 0) + delta);
            return map;
        }
        if (map == null) return null;
        int next = map.getOrDefault(part, 0) + delta;
        if (next <= 0) map.remove(part);
        else map.put(part, next);
        return map;
    }

    /// Reads a sparse part counter map safely, returning {@code 0} when {@code map} or entry is absent.
    public static int partCount(@Nullable IdentityHashMap<@Nullable PartId, Integer> map, @Nullable PartId part) {
        return map == null ? 0 : map.getOrDefault(part, 0);
    }
}
