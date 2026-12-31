package org.glavo.oruto.core.component;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.PortalKey;
import org.glavo.oruto.core.widgets.PortalMissingTargetPolicy;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Projects a subtree into a matching {@link PortalTargetWidget} while preserving logical ownership,
/// environment inheritance, {@code ErrorBoundary} routing, and {@code Activity} hibernation.
@NotNullByDefault
public final class PortalWidget extends ContainerWidget {
    /// Destination slot key resolved inside the enclosing {@link PortalRegistry}.
    private final PortalKey targetKey;
    /// Logical subtree description materialized on mount.
    private final WidgetSource contentSource;
    /// Sort order among multiple portals targeting the same slot.
    private int order;
    /// Missing-target behavior when no matching target is currently mounted.
    private PortalMissingTargetPolicy missingPolicy = PortalMissingTargetPolicy.HIDE;
    /// Whether projected content restores descendant focus when returning from hibernation.
    private boolean restoreFocus = true;
    /// Optional reactive inline-mode override.
    private @Nullable ReadableBooleanSignal inlineSignal;
    /// Static inline-mode flag used when {@link #inlineSignal} is {@code null}.
    private boolean inlineMode;
    /// Inner activity gating projected content by logical and target activity state.
    private @Nullable ActivityWidget contentActivity;
    /// Movable carrier preserving mount identity and state across inline/remote moves.
    private @Nullable MovableContent carrier;
    /// Registry active for the current mount.
    private @Nullable PortalRegistry registry;
    /// Currently attached remote target, or {@code null} when inline or missing.
    private @Nullable PortalTargetWidget currentTarget;

    /// Constructs a portal projecting {@code content} to {@code targetKey}.
    private PortalWidget(PortalKey targetKey, WidgetSource content) {
        this.targetKey = Objects.requireNonNull(targetKey, "targetKey");
        this.contentSource = Objects.requireNonNull(content, "content");
    }

    /// Creates a portal targeting {@code targetKey} with the given content source.
    public static PortalWidget to(PortalKey targetKey, WidgetSource content) {
        return new PortalWidget(targetKey, content);
    }

    /// Returns the configured destination slot key.
    public PortalKey targetKey() {
        return targetKey;
    }

    /// Returns the configured ordering priority among portals sharing the same target.
    public int order() {
        return order;
    }

    /// Configures ordering priority among portals sharing the same target.
    public PortalWidget order(int order) {
        checkBeforeMount();
        this.order = order;
        return this;
    }

    /// Configures whether content hides or falls back inline when no matching target is mounted.
    public PortalWidget whenTargetMissing(PortalMissingTargetPolicy policy) {
        checkBeforeMount();
        this.missingPolicy = Objects.requireNonNull(policy, "policy");
        return this;
    }

    /// Controls whether projected content restores focus upon returning from hibernation.
    public PortalWidget restoreFocusOnReturn(boolean enabled) {
        checkBeforeMount();
        this.restoreFocus = enabled;
        return this;
    }

    /// Configures static inline display instead of projecting into the remote target.
    public PortalWidget inline(boolean inline) {
        checkMutation();
        this.inlineSignal = null;
        if (this.inlineMode != inline) {
            this.inlineMode = inline;
            if (isMounted()) host().structure(this);
        }
        return this;
    }

    /// Configures reactive inline display toggling live via {@code MovableContent}.
    public PortalWidget inline(ReadableBooleanSignal inline) {
        checkBeforeMount();
        this.inlineSignal = Objects.requireNonNull(inline, "inline");
        return this;
    }

    /// Returns the projected carrier when currently mounted inside a remote target, or {@code null}.
    @Nullable MovableContent remoteProjectedCarrier() {
        return carrier != null && carrier.parent != this ? carrier : null;
    }

    /// Reports whether content is currently displayed inline inside this portal.
    private boolean isInlineVisible() {
        return carrier != null
                && contentActivity != null
                && carrier.parent == this
                && contentActivity.mode() == ActivityMode.VISIBLE;
    }

    /// Returns whether inline mode is currently requested.
    private boolean wantsInline() {
        return inlineSignal != null ? inlineSignal.peek() : inlineMode;
    }

    /// Updates inner activity visibility using explicit owner-active state (safe during {@link #onDeactivate()}).
    private void syncProjectedVisibility(boolean portalActive) {
        if (contentActivity == null) return;
        boolean projected = currentTarget != null && carrier != null && carrier.parent == currentTarget;
        boolean show = portalActive && (projected || wantsInline() || missingPolicy == PortalMissingTargetPolicy.INLINE);
        ActivityMode before = contentActivity.mode();
        CoreInternalAccess.setActivityVisible(contentActivity, show);
        if (currentTarget != null && before != contentActivity.mode()) {
            currentTarget.onProjectedChanged();
        }
    }

    /// Invoked when the remote target unmounts after parking the live carrier back inside this portal.
    void onTargetUnmounted() {
        currentTarget = null;
        syncProjectedVisibility(isSubtreeActive());
        if (carrier != null && isMounted()) {
            host().syncNodeActivity(carrier);
        }
    }

    /// Exposes the carrier only when displayed inline and visible.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return isInlineVisible() ? List.of(Objects.requireNonNull(carrier)) : List.of();
    }

    /// Measures zero extent when projected remotely or hidden, delegating inline when visible here.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (!isInlineVisible()) {
            return LayoutMetrics.of(limits.minWidth(), limits.minHeight());
        }
        var mc = Objects.requireNonNull(carrier);
        var metrics = cx.layout(mc, limits, cx.parentUsesBaseline());
        cx.place(mc, 0f, 0f);
        return metrics;
    }

    /// Contributes zero intrinsic extent when projected remotely or hidden.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        return isInlineVisible() ? cx.intrinsic(Objects.requireNonNull(carrier)) : 0f;
    }

    /// Materializes the retained carrier inline, registers in the scope registry, and schedules projection.
    @Override
    void attach() {
        var child = contentSource.materialize();
        var act = ActivityWidget.of(ActivityMode.HIDDEN, child).restoreFocus(restoreFocus);
        var mc = new MovableContent(act);
        mc.setLogicalOwner(this);
        contentActivity = act;
        carrier = mc;
        host().replace(this, List.of(mc));
        registry = PortalRegistry.resolve(this);
        registry.registerPortal(targetKey, this);
        if (inlineSignal != null) {
            var sig = inlineSignal;
            mountScope().effect(() -> {
                sig.get();
                host().structure(this);
            });
        }
        host().structure(this);
    }

    /// Moves the live carrier between this portal and the resolved remote target without unmounting state.
    @Override
    void reconcile() {
        if (carrier == null || contentActivity == null || registry == null) return;
        boolean wantInline = wantsInline();
        @Nullable PortalTargetWidget target = wantInline ? null : registry.targetFor(targetKey);
        if (target != null) {
            for (@Nullable Widget p = target; p != null; p = p.parent) {
                if (p == carrier || p == this) {
                    throw new IllegalStateException("Portal cannot project into a target inside its own content");
                }
            }
            if (carrier.parent != target) {
                @Nullable PortalTargetWidget previousTarget = currentTarget;
                host().move(carrier, target);
                currentTarget = target;
                if (previousTarget != null && previousTarget != target) {
                    previousTarget.onProjectedChanged();
                }
                target.sortProjectedChildren();
            }
            syncProjectedVisibility(isSubtreeActive());
            target.onProjectedChanged();
        } else {
            @Nullable PortalTargetWidget previousTarget = currentTarget;
            if (carrier.parent != this) {
                host().move(carrier, this);
            }
            currentTarget = null;
            if (previousTarget != null) {
                previousTarget.onProjectedChanged();
            }
            syncProjectedVisibility(isSubtreeActive());
            host().markDirtyInternal(this, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        }
    }

    /// Synchronizes projected visibility immediately when this portal's logical subtree wakes.
    @Override
    protected void onActivate(EffectScope scope) {
        syncProjectedVisibility(true);
        if (currentTarget != null) {
            currentTarget.onProjectedChanged();
        } else {
            markHitGeometryDirty();
            host().markDirtyInternal(this, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        }
    }

    /// Immediately hides projected content when this portal's logical subtree hibernates.
    @Override
    protected void onDeactivate() {
        syncProjectedVisibility(false);
        if (currentTarget != null) {
            currentTarget.onProjectedChanged();
        } else {
            markHitGeometryDirty();
            host().markDirtyInternal(this, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        }
    }

    /// Unregisters from the registry and disposes any carrier still mounted remotely.
    @Override
    void detach() {
        if (registry != null) {
            registry.unregisterPortal(targetKey, this);
        }
        if (carrier != null && currentTarget != null && carrier.parent == currentTarget) {
            host().disposePortalCarrier(currentTarget, carrier);
        }
        carrier = null;
        contentActivity = null;
        currentTarget = null;
        registry = null;
        clearGenerated();
    }
}
