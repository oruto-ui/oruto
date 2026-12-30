package org.glavo.oruto.core.host;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Aggregates multiple {@link ControllerCapability} drivers into a single collision-free stream
/// with category-scoped suppression, bidirectional global ID remapping, and atomic rollback on attach failure.
@NotNullByDefault
final class CompositeControllerCapability implements ControllerCapability {
    /// Ordered child driver entry paired with the device categories suppressed on that child.
    @NotNullByDefault
    record Child(ControllerCapability capability, @Unmodifiable Set<ControllerKind> suppressedKinds, boolean isNative) {
        /// Validates and copies suppressed category metadata.
        Child {
            Objects.requireNonNull(capability);
            suppressedKinds = Set.copyOf(suppressedKinds);
        }

        /// Returns whether a device of the given category should be suppressed for this child.
        boolean suppresses(ControllerKind kind) {
            return suppressedKinds.contains(kind);
        }
    }

    /// Key identifying one device within a specific child driver's local ID namespace.
    @NotNullByDefault
    private record ChildLocalKey(int childIndex, long localId) {}

    /// Tracked mapping entry tying a remapped global ID back to its owning child and local ID.
    @NotNullByDefault
    private record DeviceEntry(long globalId, int childIndex, long localId, ControllerInfo info) {
        /// Returns an updated entry reflecting new battery telemetry.
        DeviceEntry withBattery(int percent, boolean charging) {
            return new DeviceEntry(globalId, childIndex, localId, info.withBattery(percent, charging));
        }
    }

    /// Immutable ordered child drivers.
    private final @Unmodifiable List<Child> children;
    /// Guard protecting ID tables and listener state.
    private final Object lock = new Object();
    /// Lookup from child-local ID to active device entry.
    private final Map<ChildLocalKey, DeviceEntry> byLocal = new HashMap<>();
    /// Lookup from global ID to active device entry in connection order.
    private final Map<Long, DeviceEntry> byGlobal = new LinkedHashMap<>();
    /// Monotonic global ID allocator (never reused within this instance).
    private long nextGlobalId = 1L;
    /// Currently attached downstream listener.
    private @Nullable ControllerListener listener;
    /// Number of leading child drivers currently holding an active listener.
    private int attachedCount;

    /// Creates a composite aggregating the supplied ordered child entries.
    CompositeControllerCapability(@Unmodifiable List<Child> children) {
        this.children = List.copyOf(children);
    }

    /// Returns the merged, category-filtered snapshot of connected devices with remapped global IDs.
    @Override
    public @Unmodifiable List<ControllerInfo> connectedControllers() {
        synchronized (lock) {
            syncExistingLocked();
            var list = new ArrayList<ControllerInfo>(byGlobal.size());
            for (var entry : byGlobal.values()) list.add(entry.info());
            return List.copyOf(list);
        }
    }

    /// Atomically attaches listeners to all child drivers (rolling back on failure) or detaches all cleanly.
    @Override
    public void setListener(@Nullable ControllerListener next) {
        if (next == null) {
            detachAll();
            return;
        }
        synchronized (lock) {
            listener = next;
            byLocal.clear();
            byGlobal.clear();
            syncExistingLocked();
        }
        int attached = 0;
        try {
            for (int i = 0; i < children.size(); i++) {
                int childIndex = i;
                children.get(i).capability().setListener(new ChildListener(childIndex, next));
                attached++;
            }
            synchronized (lock) {
                attachedCount = attached;
            }
        } catch (RuntimeException | Error failure) {
            for (int i = attached - 1; i >= 0; i--) {
                try {
                    children.get(i).capability().setListener(null);
                } catch (RuntimeException | Error suppressed) {
                    if (suppressed != failure) failure.addSuppressed(suppressed);
                }
            }
            synchronized (lock) {
                attachedCount = 0;
                listener = null;
                byLocal.clear();
                byGlobal.clear();
            }
            throw failure;
        }
    }

    /// Routes rumble requests to the owning child driver using its local ID.
    @Override
    public boolean setRumble(long controllerId, float lowFrequency, float highFrequency, int durationMillis) {
        float low = ControllerCapability.strength(lowFrequency, durationMillis);
        float high = ControllerCapability.strength(highFrequency, durationMillis);
        @Nullable DeviceEntry entry;
        synchronized (lock) {
            entry = byGlobal.get(controllerId);
        }
        if (entry == null) return false;
        return children.get(entry.childIndex()).capability().setRumble(entry.localId(), low, high, durationMillis);
    }

    /// Routes independent trigger rumble requests to the owning child driver using its local ID.
    @Override
    public boolean setTriggerRumble(long controllerId, float leftTrigger, float rightTrigger, int durationMillis) {
        float left = ControllerCapability.strength(leftTrigger, durationMillis);
        float right = ControllerCapability.strength(rightTrigger, durationMillis);
        @Nullable DeviceEntry entry;
        synchronized (lock) {
            entry = byGlobal.get(controllerId);
        }
        if (entry == null) return false;
        return children.get(entry.childIndex()).capability()
                .setTriggerRumble(entry.localId(), left, right, durationMillis);
    }

    /// Detaches every currently attached child driver, aggregating any teardown failures before clearing state.
    private void detachAll() {
        int count;
        synchronized (lock) {
            count = attachedCount;
            attachedCount = 0;
            listener = null;
        }
        @Nullable Throwable failure = null;
        for (int i = count - 1; i >= 0; i--) {
            try {
                children.get(i).capability().setListener(null);
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (ex != failure) failure.addSuppressed(ex);
            }
        }
        synchronized (lock) {
            byLocal.clear();
            byGlobal.clear();
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Ensures devices already reported by children before listener attachment have assigned global IDs.
    private void syncExistingLocked() {
        for (int i = 0; i < children.size(); i++) {
            var child = children.get(i);
            for (var info : child.capability().connectedControllers()) {
                if (child.suppresses(info.kind())) continue;
                var key = new ChildLocalKey(i, info.id());
                if (!byLocal.containsKey(key)) {
                    registerLocked(i, info);
                }
            }
        }
    }

    /// Assigns a monotonic global ID and records the device entry.
    private DeviceEntry registerLocked(int childIndex, ControllerInfo info) {
        var key = new ChildLocalKey(childIndex, info.id());
        @Nullable var existing = byLocal.get(key);
        if (existing != null) {
            var updated = new DeviceEntry(existing.globalId(), childIndex, info.id(), info.withId(existing.globalId()));
            byLocal.put(key, updated);
            byGlobal.put(existing.globalId(), updated);
            return updated;
        }
        long globalId = nextGlobalId++;
        var entry = new DeviceEntry(globalId, childIndex, info.id(), info.withId(globalId));
        byLocal.put(key, entry);
        byGlobal.put(globalId, entry);
        return entry;
    }

    /// Resolves the remapped global ID for an active, unsuppressed child-local device.
    private @Nullable Long resolveGlobalId(int childIndex, long localId) {
        synchronized (lock) {
            @Nullable var entry = byLocal.get(new ChildLocalKey(childIndex, localId));
            return entry == null ? null : entry.globalId();
        }
    }

    /// Child-scoped listener translating local IDs to session-unique global IDs.
    @NotNullByDefault
    private final class ChildListener implements ControllerListener {
        /// Index of the owning child entry.
        private final int childIndex;
        /// Downstream listener receiving remapped events.
        private final ControllerListener downstream;

        /// Creates a forwarding listener for {@code childIndex}.
        ChildListener(int childIndex, ControllerListener downstream) {
            this.childIndex = childIndex;
            this.downstream = downstream;
        }

        @Override public void onConnected(ControllerInfo info) {
            var child = children.get(childIndex);
            if (child.suppresses(info.kind())) return;
            ControllerInfo remapped;
            synchronized (lock) {
                if (listener != downstream) return;
                remapped = registerLocked(childIndex, info).info();
            }
            downstream.onConnected(remapped);
        }

        @Override public void onDisconnected(long localId) {
            @Nullable DeviceEntry removed;
            synchronized (lock) {
                if (listener != downstream) return;
                removed = byLocal.remove(new ChildLocalKey(childIndex, localId));
                if (removed != null) byGlobal.remove(removed.globalId());
            }
            if (removed != null) downstream.onDisconnected(removed.globalId());
        }

        @Override public void onButtonChanged(long localId, GamepadButton button, boolean pressed, long time) {
            @Nullable Long gid = resolveGlobalId(childIndex, localId);
            if (gid != null) downstream.onButtonChanged(gid, button, pressed, time);
        }

        @Override public void onAxisChanged(long localId, GamepadAxis axis, float value, long time) {
            @Nullable Long gid = resolveGlobalId(childIndex, localId);
            if (gid != null) downstream.onAxisChanged(gid, axis, value, time);
        }

        @Override public void onNavigationAction(long localId, UINavigationAction action, boolean repeat, long time) {
            @Nullable Long gid = resolveGlobalId(childIndex, localId);
            if (gid != null) downstream.onNavigationAction(gid, action, repeat, time);
        }

        @Override public void onRotaryDelta(long localId, float deltaDetents, float velocityDetentsPerSec, long time) {
            @Nullable Long gid = resolveGlobalId(childIndex, localId);
            if (gid != null) downstream.onRotaryDelta(gid, deltaDetents, velocityDetentsPerSec, time);
        }

        @Override public void onBatteryChanged(long localId, int percent, boolean charging) {
            @Nullable Long gid;
            synchronized (lock) {
                if (listener != downstream) return;
                var key = new ChildLocalKey(childIndex, localId);
                @Nullable var entry = byLocal.get(key);
                if (entry == null) return;
                var updated = entry.withBattery(percent, charging);
                byLocal.put(key, updated);
                byGlobal.put(updated.globalId(), updated);
                gid = updated.globalId();
            }
            downstream.onBatteryChanged(gid, percent, charging);
        }
    }
}
