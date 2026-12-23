package cloud.oruto.core.component;

import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.EffectScope;
import cloud.oruto.base.reactive.IntSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.MountGuard;
import cloud.oruto.core.MountId;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.IntrinsicContext;
import cloud.oruto.core.layout.IntrinsicKind;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutGeometry;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.layout.LayoutParticipant;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.StyleResolver;
import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.widgets.VirtualList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thin retained node. A mount owns its effects, while extension slots are paid for on demand.
@SuppressWarnings("exports")
@NotNullByDefault
public abstract class Widget implements LayoutParticipant {
    /// Optional exact extent, subject to parent limits.
    private static final PropertyKey<Size> FIXED = new PropertyKey<>();
    /// Whether the scene fragment may be shared across commits.
    private static final PropertyKey<Boolean> REPAINT = new PropertyKey<>();
    /// Independent of user business keys.
    private static final AtomicLong NEXT = new AtomicLong();
    /// Sheet installed by the application.
    static final PropertyKey<StyleSheet> SHEET = new PropertyKey<>();
    /// Style state exists only while needed.
    static final PropertyKey<StyleResolver> RESOLVER = new PropertyKey<>();
    /// Direct mount access avoids parent walks during layout and projection.
    static final PropertyKey<WidgetHost> HOST = new PropertyKey<>();
    /// Stable across remounts.
    private final long nodeId = NEXT.incrementAndGet();
    /// Retained tree links.
    @Nullable Widget parent;
    /// Immutable direct-child snapshot.
    @Unmodifiable List<Widget> children = List.of();
    /// Incremented on detach, including failed mounts.
    MountId mountId = new MountId(nodeId, 0);
    /// Pseudo-class membership.
    private int pseudoStateMask;
    /// Domains pending publication.
    int dirtyMask;
    /// Inherited snapshot, retained for delayed callbacks.
    Environment environment = Environment.empty();
    /// Subscription lifetime for this mount.
    @Nullable EffectScope mountScope;
    /// Alternating typed keys and values. No array for nodes without extension data.
    private @Nullable Object @Nullable [] properties;

    /// Starts detached.
    protected Widget() {}

    /// Stable node identity.
    public final long nodeId() {
        return nodeId;
    }

    /// Current generation, including after unmount.
    public final MountId mountId() {
        return mountId;
    }

    /// Whether the current binding is still alive.
    public final boolean isMounted() {
        return mountScope != null && !mountScope.isDisposed();
    }

    /// Captures this particular binding.
    public final MountGuard mountGuard() {
        return new MountGuard(this);
    }

    /// Active subscription lifetime.
    public final EffectScope mountScope() {
        if (!isMounted()) throw new IllegalStateException("Detached widget");
        return Objects.requireNonNull(mountScope);
    }

    /// Direct parent, absent for roots.
    public final @Nullable Widget parent() {
        return parent;
    }

    /// Children in retained order.
    public final @Unmodifiable List<Widget> children() {
        return children;
    }

    /// Inherited environment at mount.
    public final Environment environment() {
        return environment;
    }

    /// Pending domain bits.
    public final int dirtyMask() {
        return dirtyMask;
    }

    /// Active pseudo states.
    public final int pseudoStateMask() {
        return pseudoStateMask;
    }

    /// Reads a sparse extension by identity.
    @SuppressWarnings("unchecked")
    public final <T> @Nullable T property(PropertyKey<T> key) {
        Objects.requireNonNull(key);
        if (properties != null) {
            for (int i = 0; i < properties.length; i += 2) {
                if (properties[i] == key) return (T) properties[i + 1];
            }
        }
        return null;
    }

    /// Updates a sparse slot without publishing an invalidation.
    final <T> void store(PropertyKey<T> key, @Nullable T value) {
        int free = -1;
        if (properties != null) {
            for (int i = 0; i < properties.length; i += 2) {
                if (properties[i] == key) {
                    properties[i] = value == null ? null : key;
                    properties[i + 1] = value;
                    return;
                }
                if (properties[i] == null) free = i;
            }
        }
        if (value == null) return;
        if (free < 0) {
            free = properties == null ? 0 : properties.length;
            properties = properties == null ? new Object[4] : Arrays.copyOf(properties, free * 2);
        }
        properties[free] = key;
        properties[free + 1] = value;
    }

    /// Sets an extension or removes it with null.
    public final <T> Widget setProperty(PropertyKey<T> key, @Nullable T value) {
        checkMutation();
        if (!Objects.equals(property(key), value)) {
            store(key, value);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Builds an immutable local sheet.
    public Widget style(Consumer<StyleBuilder> configurer) {
        checkMutation();
        var builder = new StyleBuilder();
        configurer.accept(builder);
        return style(builder.build());
    }

    /// Replaces the local sheet and disconnects stale bindings.
    public Widget style(StyleSheet sheet) {
        checkMutation();
        Objects.requireNonNull(sheet);
        @Nullable StyleResolver old = property(RESOLVER);
        if (old != null) old.replace(sheet);
        store(SHEET, sheet);
        markDirty(DirtyDomain.STYLE);
        return this;
    }

    /// Winning declaration from the last resolution.
    public final <T> T target(StyleKey<T> key) {
        @Nullable StyleResolver style = property(RESOLVER);
        return style == null ? key.defaultValue() : style.target(key);
    }

    /// Current animated presentation.
    public final <T> T presented(StyleKey<T> key) {
        @Nullable StyleResolver style = property(RESOLVER);
        return style == null ? key.defaultValue() : style.presented(key);
    }

    /// Toggles one pseudo state and schedules resolution on a change.
    public final Widget setPseudoState(PseudoState state, boolean active) {
        checkMutation();
        int updated = active ? pseudoStateMask | state.mask() : pseudoStateMask & ~state.mask();
        if (updated != pseudoStateMask) {
            pseudoStateMask = updated;
            markDirty(DirtyDomain.STYLE);
        }
        return this;
    }

    /// Invalidates one domain within the phase's mutation policy.
    public final void markDirty(DirtyDomain domain) {
        if (mountScope != null) host().invalidate(this, domain);
        else dirtyMask |= domain.mask();
    }

    /// Finds the current writer via the mount's sparse extension slots.
    final WidgetHost host() {
        @Nullable WidgetHost host = property(HOST);
        if (host == null) throw new IllegalStateException("Detached tree");
        host.checkThread();
        return host;
    }

    /// Detached descriptions can be configured while building.
    protected final void checkMutation() {
        if (mountScope != null) host().checkExternalMutation();
    }

    /// Initializes static children, registers effects or builds the component once.
    void attach() {
        onMount();
    }

    /// Registers bindings for this mount only.
    protected void onMount() {}

    /// Current single-writer host.
    protected final UiRuntime runtime() {
        return host().runtime();
    }

    /// Schedules reconciliation and layout when a tracked input changes.
    protected final void watchLayout(Runnable effect) {
        watchLayoutChange(() -> {
            effect.run();
            return true;
        });
    }

    /// Tracks a binding while suppressing equal outputs.
    protected final void watchLayoutChange(BooleanSupplier changed) {
        var owner = host();
        owner.checkBinding(this);
        mountScope().effect(() -> {
            if (changed.getAsBoolean()) owner.bindingChanged(this);
        });
    }

    /// Updates the framework-owned inputs of a retained viewport row.
    protected final <T> void updateRow(Signal<T> item, T value, IntSignal index, int position) {
        if (!(this instanceof VirtualList<?>)) throw new IllegalStateException("Not a virtual list");
        host().update(item, value, index, position);
    }

    /// Releases generated child descriptions on unmount.
    void detach() {
        onUnmount();
    }

    /// Releases generated descriptions after the mount scope closes.
    protected void onUnmount() {}

    /// Removes ownership of descriptions produced by this mount.
    protected final void clearGenerated() {
        if (mountScope != null) throw new IllegalStateException("Live children require reconciliation");
        for (var child : children) child.parent = null;
        children = List.of();
    }

    /// Default nodes have no structural selection.
    void reconcile() {
        onReconcile();
    }

    /// Reconciles tracked inputs in document order.
    protected void onReconcile() {}

    /// Pins the local size to the extent permitted by the parent.
    public Widget fixedSize(float width, float height) {
        checkMutation();
        store(FIXED, new Size(width, height));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Requested extent, if explicitly fixed.
    public final @Nullable Size fixedSize() {
        return property(FIXED);
    }

    /// Enables reuse of this immutable scene fragment.
    public final Widget repaintBoundary(boolean enabled) {
        return setProperty(REPAINT, enabled ? Boolean.TRUE : null);
    }

    /// Whether scene projection can cache this subtree.
    public final boolean isRepaintBoundary() {
        return Boolean.TRUE.equals(property(REPAINT));
    }

    /// Geometry of the active binding, or null before layout.
    public final @Nullable LayoutGeometry layoutGeometry() {
        return isMounted() ? runtime().layoutEngine().geometry(this) : null;
    }

    /// Final measurements in the most recent layout pass, excluding cache hits.
    public final int measureCount() {
        return isMounted() ? runtime().layoutEngine().measureCount(this) : 0;
    }

    /// Whether this subtree needs fresh paint commands or placement.
    public final boolean subtreePaintDirty() {
        return !isMounted() || runtime().layoutEngine().subtreePaintDirty(this);
    }

    /// Transparent wrappers forward constraints, placing all children at the origin.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        float width = constraints.minWidth(), height = constraints.minHeight();
        float alphabetic = Float.NaN, central = Float.NaN;
        for (var child : children) {
            boolean first = child == children.getFirst();
            var m = cx.layout(child, constraints, first && cx.parentUsesBaseline());
            if (first) {
                alphabetic = m.alphabeticBaseline();
                central = m.centralBaseline();
            }
            width = Math.max(width, m.width());
            height = Math.max(height, m.height());
            cx.place(child, 0, 0);
        }
        return new LayoutMetrics(width, height, alphabetic, central);
    }

    /// A transparent wrapper's preferred size is its largest child contribution.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        float value = 0;
        for (var child : children) value = Math.max(value, cx.intrinsic(child));
        return value;
    }

    /// Wrappers can forward a child's changing baseline.
    @Override
    public boolean exportsDynamicBaseline() {
        return !children.isEmpty();
    }

    /// Ordinary widgets share the enclosing coordinate space.
    @Override
    public boolean isViewportClipBoundary() {
        return false;
    }

    /// Providers override the environment inherited by immediate descendants.
    Environment childEnvironment() {
        return environment;
    }
}
