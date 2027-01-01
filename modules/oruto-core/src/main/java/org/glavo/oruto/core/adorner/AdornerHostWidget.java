package org.glavo.oruto.core.adorner;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Overlay container exposing {@link Environment#ADORNER_HOST} so descendant widgets can attach
/// hit-testable interactive adorners outside clipping ancestors without causing layout loops.
@NotNullByDefault
public final class AdornerHostWidget extends ContainerWidget implements AdornerHostController {
    /// Fallback empty geometry before the first commit populates target bounds.
    private static final AdornerGeometry EMPTY_GEOMETRY = new AdornerGeometry(
            Rect.EMPTY, Rect.EMPTY, Rect.EMPTY, Affine.IDENTITY, Size.ZERO, 1f);

    /// Mirrors the adorned target's logical environment (themes, locale, density) onto an interactive adorner.
    @NotNullByDefault
    private static final class EnvironmentMirror extends ContainerWidget {
        /// Target whose environment is mirrored.
        private final Widget target;
        /// Last environment snapshot observed from {@link #target}.
        private @Nullable Environment lastTargetEnv;

        /// Creates a mirror wrapping {@code built}.
        EnvironmentMirror(Widget target, Widget built) {
            this.target = target;
            this.lastTargetEnv = target.environment();
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            children(built);
        }

        /// Refreshes descendants if the target's logical environment changed.
        void syncEnvironment() {
            if (!target.isMounted()) return;
            Environment current = target.environment();
            if (!Objects.equals(lastTargetEnv, current)) {
                lastTargetEnv = current;
                refreshChildEnvironment();
            }
        }

        @Override
        protected Environment childEnvironment() {
            if (!target.isMounted()) return environment();
            return Environment.mergeSurfaceOverrides(target.environment(), environment());
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            if (children().isEmpty()) return LayoutMetrics.of(0f, 0f);
            var child = children().getFirst();
            var m = cx.layout(child, constraints, false);
            cx.place(child, 0f, 0f);
            return m;
        }
    }

    /// Isolated slot holding one anchored interactive adorner and syncing placement from committed geometry.
    @NotNullByDefault
    private static final class AdornerSlot extends ContainerWidget {
        /// Adorned target widget.
        final Widget target;
        /// Optional logical sub-part within {@link #target}.
        final @Nullable PartId part;
        /// Visibility suppression rule.
        final AdornerVisibility visibility;
        /// Reactive geometry feed consumed by the adorner subtree.
        final Signal<AdornerGeometry> geomSignal;
        /// Activity gate matching target activation, clip visibility, and modal blocking.
        final ActivityWidget activity;
        /// Logical environment mirror bound to {@link #target}.
        final EnvironmentMirror envMirror;
        /// Whether this slot is currently visible and hit-testable.
        private boolean visible;
        /// Last geometry applied to placement.
        private @Nullable AdornerGeometry lastGeom;
        /// Last host viewport origin subtracted when placing into overlay coordinates.
        private float hostX;
        /// Last host viewport origin Y subtracted when placing into overlay coordinates.
        private float hostY;

        /// Creates a slot wrapping the built adorner inside {@code activity} and {@code envMirror}.
        AdornerSlot(Widget target, @Nullable PartId part, AdornerVisibility visibility,
                    Signal<AdornerGeometry> geomSignal, ActivityWidget activity, EnvironmentMirror envMirror) {
            this.target = target;
            this.part = part;
            this.visibility = visibility;
            this.geomSignal = geomSignal;
            this.activity = activity;
            this.envMirror = envMirror;
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            children(activity);
        }

        /// Synchronizes visibility, environment, and world placement using epsilon guards.
        boolean sync(boolean nextVisible, @Nullable AdornerGeometry nextGeom, float nextHostX, float nextHostY) {
            envMirror.syncEnvironment();
            boolean changed = false;
            if (this.visible != nextVisible) {
                this.visible = nextVisible;
                if (activity instanceof org.glavo.oruto.core.component.ActivityModeHost modeHost) {
                    modeHost.setActivityVisible(nextVisible);
                }
                changed = true;
            }
            if (nextGeom != null && (lastGeom == null || !lastGeom.approximatelyEquals(nextGeom))) {
                lastGeom = nextGeom;
                geomSignal.set(nextGeom);
                changed = true;
            }
            if (Math.abs(hostX - nextHostX) > 1e-3f || Math.abs(hostY - nextHostY) > 1e-3f) {
                hostX = nextHostX;
                hostY = nextHostY;
                changed = true;
            }
            if (changed) {
                markSubtreePaintDirty();
                CommitPhase phase = isMounted() ? runtime().currentPhase() : CommitPhase.IDLE;
                if (isMounted() && phase != CommitPhase.STRUCTURAL_RECONCILIATION
                        && phase != CommitPhase.LAYOUT_AND_SNAP && phase != CommitPhase.SCENE_PROJECTION) {
                    markDirty(DirtyDomain.LAYOUT);
                }
            }
            return changed;
        }

        /// Requests repaint/layout of only this isolated overlay slot.
        void invalidateSlot() {
            markSubtreePaintDirty();
            if (isMounted()) markDirty(DirtyDomain.LAYOUT);
        }

        @Override
        public @Unmodifiable List<Widget> activeChildren() {
            return visible ? List.of(activity) : List.of();
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            if (!visible || lastGeom == null) {
                return LayoutMetrics.of(0f, 0f);
            }
            var m = cx.layout(activity, BoxConstraints.loose(lastGeom.viewportSize()), false);
            cx.place(activity, lastGeom.visualWorldBounds().x() - hostX,
                    lastGeom.visualWorldBounds().y() - hostY);
            return m;
        }
    }

    /// Elevated passthrough overlay holding all active {@link AdornerSlot} instances.
    @NotNullByDefault
    private static final class AdornerOverlay extends ContainerWidget {
        /// Creates a passthrough overlay at standard non-modal overlay rank (`1`).
        AdornerOverlay() {
            hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        }

        @Override public boolean isOverlay() {
            return true;
        }

        @Override public boolean isEscapeOnBackEnabled() {
            return false;
        }

        /// Replaces active slot children from {@code slots}.
        void syncSlots(ArrayList<SlotEntry> slots) {
            var widgets = new ArrayList<Widget>(slots.size());
            for (int i = 0; i < slots.size(); i++) {
                widgets.add(slots.get(i).slot);
            }
            children(widgets);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            var loose = BoxConstraints.loose(new Size(
                    Float.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : constraints.minWidth(),
                    Float.isFinite(constraints.maxHeight()) ? constraints.maxHeight() : constraints.minHeight()));
            var list = children();
            for (int i = 0; i < list.size(); i++) {
                var slot = list.get(i);
                cx.layout(slot, loose, false);
                cx.place(slot, 0f, 0f);
            }
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
    }

    /// Tracks one registered interactive adorner and its disposal cleanup.
    @NotNullByDefault
    private static final class SlotEntry {
        /// Isolated overlay slot widget.
        final AdornerSlot slot;
        /// Live flag preventing duplicate removal.
        boolean active = true;

        /// Creates a slot entry.
        SlotEntry(AdornerSlot slot) {
            this.slot = slot;
        }
    }

    /// Primary content subtree wrapped by this host.
    private @Nullable Widget content;
    /// Unclipped elevated overlay layer hosting interactive adorners.
    private final AdornerOverlay overlay = new AdornerOverlay();
    /// Live interactive adorner entries.
    private final ArrayList<SlotEntry> entries = new ArrayList<>();
    /// Coalesces deferred overlay child synchronizations requested during structural reconciliation.
    private boolean overlaySyncScheduled;

    /// Creates an empty adorner host.
    public AdornerHostWidget() {
        children(overlay);
    }

    /// Creates an adorner host wrapping {@code content}.
    public static AdornerHostWidget of(WidgetSource content) {
        return new AdornerHostWidget().child(content);
    }

    /// Replaces the primary content subtree while keeping the elevated overlay attached.
    public AdornerHostWidget child(@Nullable WidgetSource child) {
        checkMutation();
        content = child == null ? null : child.materialize();
        if (content == null) {
            children(overlay);
        } else {
            children(content, overlay);
        }
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    @Override
    protected Environment childEnvironment() {
        return environment().with(Environment.ADORNER_HOST, this);
    }

    @Override
    protected void onActivate(org.glavo.oruto.base.reactive.EffectScope scope) {
        runtime().adorners().registerHostSync(scope, this::syncFromHits);
        if (!entries.isEmpty()) {
            scheduleOverlaySync();
        }
    }

    @Override
    public AdornerHandle attachWidget(Widget target, @Nullable PartId part, AdornerVisibility visibility,
                                      Function<ReadableSignal<AdornerGeometry>, WidgetSource> builder) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(visibility, "visibility");
        Objects.requireNonNull(builder, "builder");
        if (!target.isMounted()) {
            throw new IllegalStateException("Cannot attach interactive adorner to an unmounted widget");
        }
        @Nullable HitTestSnapshot hits = runtime().lastHitTestSnapshot();
        @Nullable EvaluatedPose pose = runtime().visualPose();
        @Nullable AdornerGeometry initial = hits == null ? null : AdornerRegistry.computeGeometry(hits, target, part, pose);
        var geomSignal = Signal.of(initial != null ? initial : EMPTY_GEOMETRY);
        Widget built = Objects.requireNonNull(builder.apply(geomSignal), "adorner content").materialize();
        var envMirror = new EnvironmentMirror(target, built);
        var activity = ActivityWidget.of(ActivityMode.HIDDEN, envMirror).restoreFocus(false);
        var slot = new AdornerSlot(target, part, visibility, geomSignal, activity, envMirror);
        var entry = new SlotEntry(slot);
        entries.add(entry);
        scheduleOverlaySync();
        if (hits != null && runtime().currentPhase() != CommitPhase.STRUCTURAL_RECONCILIATION) {
            Affine hostTransform = hits.visualTransform(this, null, pose);
            float hx = hostTransform == null ? 0f : hostTransform.m02();
            float hy = hostTransform == null ? 0f : hostTransform.m12();
            boolean visible = target.isSubtreeActive() && initial != null
                    && !hits.isBlocked(target, part, pose)
                    && (visibility == AdornerVisibility.ALWAYS_WHILE_ACTIVE || initial.isVisibleInClip());
            slot.sync(visible, initial, hx, hy);
        }
        Subscription cleanup = target.mountScope().onDispose(() -> removeEntry(entry));
        return new AdornerHandle() {
            @Override public void close() {
                removeEntry(entry);
                cleanup.unsubscribe();
            }

            @Override public void invalidate() {
                if (entry.active) slot.invalidateSlot();
            }
        };
    }

    /// Synchronizes overlay children immediately when safe, or defers until post-commit.
    private void scheduleOverlaySync() {
        if (!isMounted() || runtime().isClosed()) return;
        CommitPhase phase = runtime().currentPhase();
        if (overlay.isMounted() && (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH)) {
            overlay.syncSlots(entries);
            return;
        }
        if (overlaySyncScheduled) return;
        overlaySyncScheduled = true;
        var guard = mountGuard();
        runtime().scheduleAfterCommit(() -> {
            overlaySyncScheduled = false;
            if (guard.isAlive() && !runtime().isClosed() && overlay.isMounted()) {
                overlay.syncSlots(entries);
            }
        });
    }

    /// Removes an interactive adorner entry idempotently.
    private void removeEntry(SlotEntry entry) {
        if (!entry.active) return;
        entry.active = false;
        entries.remove(entry);
        scheduleOverlaySync();
    }

    /// Post-commit callback synchronizing all interactive slots against committed hit geometry.
    private void syncFromHits(HitTestSnapshot hits, @Nullable EvaluatedPose pose) {
        if (entries.isEmpty() || !isMounted()) return;
        @Nullable Affine hostTransform = hits.visualTransform(this, null, pose);
        float hx = hostTransform == null ? 0f : hostTransform.m02();
        float hy = hostTransform == null ? 0f : hostTransform.m12();
        for (int i = 0; i < entries.size(); i++) {
            var slot = entries.get(i).slot;
            if (!slot.target.isMounted()) continue;
            boolean active = slot.target.isSubtreeActive() && !hits.isBlocked(slot.target, slot.part, pose);
            @Nullable AdornerGeometry geom = active
                    ? AdornerRegistry.computeGeometry(hits, slot.target, slot.part, pose) : null;
            boolean visible = active && geom != null
                    && (slot.visibility == AdornerVisibility.ALWAYS_WHILE_ACTIVE || geom.isVisibleInClip());
            slot.sync(visible, geom, hx, hy);
        }
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        LayoutMetrics m = LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        if (content != null) {
            m = cx.layout(content, constraints, cx.parentUsesBaseline());
            cx.place(content, 0f, 0f);
        }
        cx.layout(overlay, BoxConstraints.tight(new Size(m.width(), m.height())), false);
        cx.place(overlay, 0f, 0f);
        return m;
    }
}
