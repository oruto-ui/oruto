package cloud.oruto.core.component;

import cloud.oruto.base.reactive.EffectScope;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.MountGuard;
import cloud.oruto.core.MountId;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.StyleResolver;
import cloud.oruto.core.style.StyleSheet;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thin retained node. A mount owns its effects, while extension slots are paid for on demand.
@SuppressWarnings("exports")
@NotNullByDefault
public abstract class Widget {
    /// Independent of user business keys.
    private static final AtomicLong NEXT = new AtomicLong();
    /// Sheet installed by the application.
    static final PropertyKey<StyleSheet> SHEET = new PropertyKey<>();
    /// Style state exists only while needed.
    static final PropertyKey<StyleResolver> RESOLVER = new PropertyKey<>();
    /// Only the root stores a host reference.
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
    public final Widget style(Consumer<StyleBuilder> configurer) {
        checkMutation();
        var builder = new StyleBuilder();
        configurer.accept(builder);
        return style(builder.build());
    }

    /// Replaces the local sheet and disconnects stale bindings.
    public final Widget style(StyleSheet sheet) {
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

    /// Finds the owner via parent links without a per-node runtime field.
    final WidgetHost host() {
        Widget root = this;
        while (root.parent != null) root = root.parent;
        @Nullable WidgetHost host = root.property(HOST);
        if (host == null) throw new IllegalStateException("Detached tree");
        host.checkThread();
        return host;
    }

    /// Detached descriptions can be configured while building.
    final void checkMutation() {
        if (mountScope != null) host().checkExternalMutation();
    }

    /// Initializes static children, registers effects or builds the component once.
    void attach() {}

    /// Releases generated child descriptions on unmount.
    void detach() {}

    /// Removes ownership of descriptions produced by this mount.
    final void clearGenerated() {
        for (var child : children) child.parent = null;
        children = List.of();
    }

    /// Default nodes have no structural selection.
    void reconcile() {}

    /// Providers override the environment inherited by immediate descendants.
    Environment childEnvironment() {
        return environment;
    }
}
