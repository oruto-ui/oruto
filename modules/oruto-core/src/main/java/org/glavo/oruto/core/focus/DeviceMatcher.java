package org.glavo.oruto.core.focus;

import java.util.Objects;
import java.util.function.Predicate;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.jetbrains.annotations.NotNullByDefault;

/// Predicate selecting connected input devices for a {@link NavigationBinding}.
@FunctionalInterface
@NotNullByDefault
public interface DeviceMatcher {
    /// Tests whether {@code info} matches at its zero-based slot index among connected devices
    /// of the same {@link ControllerKind}.
    boolean matches(ControllerInfo info, int kindSlotIndex);

    /// Matches a single exact global controller identifier from {@link ControllerInfo#id()}.
    static DeviceMatcher byId(long controllerId) {
        return (info, slot) -> info.id() == controllerId;
    }

    /// Matches devices of {@code kind} occupying the deterministic zero-based {@code slotIndex}.
    static DeviceMatcher byKindAndSlot(ControllerKind kind, int slotIndex) {
        Objects.requireNonNull(kind, "kind");
        if (slotIndex < 0) throw new IllegalArgumentException("slotIndex must be >= 0");
        return (info, slot) -> info.kind() == kind && slot == slotIndex;
    }

    /// Matches any connected device belonging to {@code kind}.
    static DeviceMatcher anyOfKind(ControllerKind kind) {
        Objects.requireNonNull(kind, "kind");
        return (info, slot) -> info.kind() == kind;
    }

    /// Matches devices satisfying an arbitrary {@link ControllerInfo} predicate.
    static DeviceMatcher matching(Predicate<ControllerInfo> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return (info, slot) -> predicate.test(info);
    }
}
