package org.glavo.oruto.core.component;

import java.util.Objects;
import org.glavo.oruto.core.MountId;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Transactional single-target attachment manager for imperative Oruto controllers.
///
/// Supports seamless handoff during {@link WidgetHost#replace} when the previous owner belongs
/// to a retiring subtree (restoring the previous attachment on rollback), while rejecting true
/// concurrent double-attachment in the same active tree.
@NotNullByDefault
public final class ControllerAttachment<T> {
    /// Human-readable controller name used in diagnostics.
    private final String controllerName;
    /// Optional listener invoked whenever attachment state changes.
    private final @Nullable Runnable onBindingChanged;
    /// Currently attached widget owner, if any.
    private @Nullable Widget activeOwner;
    /// Mount identity of {@link #activeOwner}.
    private @Nullable MountId activeMount;
    /// Active controller target object.
    private @Nullable T activeTarget;
    /// Owning UI thread captured while attached.
    private @Nullable Thread ownerThread;

    /// Creates an attachment tracker without a change listener.
    public ControllerAttachment(String controllerName) {
        this(controllerName, null);
    }

    /// Creates an attachment tracker notifying {@code onBindingChanged} on transitions.
    public ControllerAttachment(String controllerName, @Nullable Runnable onBindingChanged) {
        this.controllerName = Objects.requireNonNull(controllerName, "controllerName");
        this.onBindingChanged = onBindingChanged;
    }

    /// Attaches {@code target} owned by mounted {@code owner}, handing off transactionally from retiring owners.
    public void attach(Widget owner, T target) {
        attach(owner, target, null);
    }

    /// Attaches {@code target} owned by mounted {@code owner}, running {@code onRollback} if an enclosing replace fails.
    public void attach(Widget owner, T target, @Nullable Runnable onRollback) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(target, "target");
        if (!owner.isMounted()) {
            throw new IllegalStateException(controllerName + " owner widget must be mounted before attach");
        }
        MountId mountId = owner.mountId();
        if (activeOwner == owner && activeTarget == target && Objects.equals(activeMount, mountId)) {
            return;
        }
        if (activeOwner != null) {
            Widget prevOwner = activeOwner;
            MountId prevMount = activeMount;
            T prevTarget = activeTarget;
            Thread prevThread = ownerThread;
            if (!owner.host().isRetiring(prevOwner)) {
                throw new IllegalStateException(controllerName + " is already attached to another live widget");
            }
            // Restore prior binding before invoking caller rollback if replace() aborts during attach.
            if (onRollback != null) {
                owner.host().onReplaceRollback(onRollback);
            }
            owner.host().onReplaceRollback(() -> {
                activeOwner = prevOwner;
                activeMount = prevMount;
                activeTarget = prevTarget;
                ownerThread = prevThread;
                notifyChanged();
            });
        }
        activeOwner = owner;
        activeMount = mountId;
        activeTarget = target;
        ownerThread = Thread.currentThread();
        notifyChanged();
    }

    /// Detaches only when the caller matches the current owner and mount generation.
    public void detach(Widget owner, MountId mountId) {
        if (activeOwner != owner || !Objects.equals(activeMount, mountId)) {
            return;
        }
        activeOwner = null;
        activeMount = null;
        activeTarget = null;
        ownerThread = null;
        notifyChanged();
    }

    /// Reports whether this controller currently holds a live target.
    public boolean isAttached() {
        return activeTarget != null;
    }

    /// Returns the currently attached target, or {@code null}.
    public @Nullable T target() {
        return activeTarget;
    }

    /// Returns the currently attached owner widget, or {@code null}.
    public @Nullable Widget owner() {
        return activeOwner;
    }

    /// Enforces single-writer thread affinity while attached.
    public void checkThread() {
        var thread = ownerThread;
        if (thread != null && Thread.currentThread() != thread) {
            throw new IllegalStateException(controllerName + " must be accessed from its owning UI thread");
        }
    }

    /// Fires the optional attachment-change listener.
    private void notifyChanged() {
        if (onBindingChanged != null) onBindingChanged.run();
    }
}
