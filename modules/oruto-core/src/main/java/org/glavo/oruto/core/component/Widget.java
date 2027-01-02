package org.glavo.oruto.core.component;

import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SharedElementKey;
import org.glavo.oruto.core.animation.SharedElementMode;
import org.glavo.oruto.core.animation.SharedElementSpec;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.core.animation.LayoutAnimationMode;
import org.glavo.oruto.core.animation.LayoutAnimationSpec;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.composition.CompositionTrack;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.scene.composition.ScrollExpression;
import org.glavo.oruto.core.scroll.ScrollTransformSpec;
import org.glavo.oruto.core.dnd.DragActivation;
import org.glavo.oruto.core.dnd.DragSourceHandler;
import org.glavo.oruto.core.dnd.WidgetDropHandler;
import org.glavo.oruto.core.focus.*;
import org.glavo.oruto.core.input.GamepadAxisEvent;
import org.glavo.oruto.core.input.GamepadButtonEvent;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.base.reactive.WatchCallback;
import org.glavo.oruto.base.reactive.WatchOptions;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticActionHandler;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticProperties;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.GestureRecognizer;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.layout.LayoutParticipant;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleInspection;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StylePropertyTrace;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.StyleSheet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;
import org.jetbrains.annotations.Unmodifiable;

/// Thin retained node. A mount owns its effects, while extension slots are paid for on demand.
@NotNullByDefault
public abstract non-sealed class Widget implements WidgetSource, LayoutParticipant {
    /// Optional tag registration.
    private static final PropertyKey<String> TAG = new PropertyKey<>();
    /// Optional name registration.
    private static final PropertyKey<String> NAME = new PropertyKey<>();
    /// Optional sensitive registration.
    private static final PropertyKey<Boolean> SENSITIVE = new PropertyKey<>();
    /// Optional opt-out from inherited redaction reasons.
    private static final PropertyKey<Boolean> UNREDACTED = new PropertyKey<>();
    /// Optional pre-mount dynamic property effect binders attached on every mount.
    private static final PropertyKey<List<Consumer<EffectScope>>> MOUNT_EFFECTS = new PropertyKey<>();
    /// Optional foreground activation callbacks invoked for each active scope lifetime.
    private static final PropertyKey<List<Consumer<EffectScope>>> ACTIVE_HOOKS = new PropertyKey<>();
    /// Optional additive overlay painters attached by directives such as {@code WidgetDirectives.indication}.
    private static final PropertyKey<List<OverlayPainter>> OVERLAY_PAINTERS = new PropertyKey<>();
    /// Optional four-phase nested scroll connection consulted by descendant scroll drivers.
    private static final PropertyKey<NestedScrollConnection> NESTED_SCROLL_CONNECTION = new PropertyKey<>();

    /// Single keyboard accelerator binding attached to a widget.
    @NotNullByDefault
    public record AcceleratorBinding(
            KeyboardAccelerator accelerator,
            Runnable action,
            @Nullable BooleanSupplier enabled,
            @Nullable String description) {
        /// Creates a binding without a prefix-hint description.
        public AcceleratorBinding(KeyboardAccelerator accelerator, Runnable action, @Nullable BooleanSupplier enabled) {
            this(accelerator, action, enabled, null);
        }
    }

    /// Platform-resolved {@link StandardShortcut} binding attached to a widget.
    @NotNullByDefault
    public record StandardShortcutBinding(
            StandardShortcut shortcut,
            Runnable action,
            @Nullable BooleanSupplier enabled,
            @Nullable String description) {}
    /// Independent of user business keys.
    private static final AtomicLong NEXT = new AtomicLong();
    /// Sheet installed by the application.
    static final PropertyKey<StyleSheet> SHEET = WidgetStyleSupport.SHEET;
    /// Style state exists only while needed.
    static final PropertyKey<StyleResolver> RESOLVER = WidgetStyleSupport.RESOLVER;
    /// Direct mount access avoids sparse slot lookups during layout and projection.
    @Nullable WidgetHost host;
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
    /// Distance from the mounted root.
    int depth;
    /// Overlay membership independent of modal barrier rank.
    boolean overlay;
    /// Fast flag avoiding post-route observation loops when no widget on the route opted in.
    boolean hasObservedListeners;
    /// Pending projection along a dirty path.
    boolean subtreePaintDirty = true;
    /// Membership in the publication and style queues.
    boolean queuedDirty, queuedStyle;
    /// Last style pass that included this mount.
    long styleResolvedPass;

    /// Mounting depth below the root, zero for the root and detached nodes.
    public final int depth() {
        return depth;
    }

    /// Invalidates hit testing without forcing layout.
    protected final void markHitGeometryDirty() {
        if (mountScope != null) host().markHitGeometryDirty();
    }

    /// Marks this node and its ancestors for scene re-projection without scheduling layout.
    protected final void markSubtreePaintDirty() {
        if (mountScope != null) host().markSubtreePaintDirty(this);
    }
    /// Inherited snapshot, retained for delayed callbacks.
    Environment environment = Environment.empty();
    /// Subscription lifetime for this mount.
    @Nullable EffectScope mountScope;
    /// False while hibernated inside a hidden ancestor {@code ActivityWidget}.
    boolean subtreeActive = true;
    /// Foreground effect lifetime, non-null iff this widget is mounted and active.
    @Nullable EffectScope activeScope;
    /// Alternating typed keys and values. No array for nodes without extension data.
    private @Nullable Object @Nullable [] properties;

    /// Starts detached.
    protected Widget() {}

    /// Optional earlier part that groups this part in the accessibility tree.
    public @Nullable PartId semanticParentPart(PartId part) {
        return null;
    }

    /// Optional local rounded focus indicator geometry for the top-level focus overlay.
    /// Returning {@code null} uses the widget's bounds and the active style's default radii.
    public @Nullable RoundedRect focusVisualBounds(Rect localBounds) {
        return null;
    }

    /// Whether this widget uses the top-level unclipped dual-ring focus overlay when configured.
    public boolean usesOverlayFocusRing() {
        return true;
    }

    /// Explicit accessibility role, or null for automatic projection.
    public @Nullable SemanticRole semanticRole() {
        return null;
    }

    /// Additional selection and disclosure flags for the widget or a named part.
    public int semanticFlags(@Nullable PartId part) {
        return 0;
    }

    /// Lower limit of an optional accessible range.
    public @Nullable Double semanticValueMin() {
        return null;
    }

    /// Upper limit of an optional accessible range.
    public @Nullable Double semanticValueMax() {
        return null;
    }

    /// Current accessible range value, absent for indeterminate progress.
    public @Nullable Double semanticValueNow() {
        return null;
    }

    /// Whether this focusable target participates in sequential navigation.
    public boolean isTabStop(@Nullable PartId part) {
        return true;
    }

    /// Whether a specific part blocks activation independently of its owner.
    public boolean isPartDisabled(PartId part) {
        return false;
    }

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

    /// Whether this widget is mounted and not hibernated by a hidden ancestor {@code ActivityWidget}.
    public final boolean isSubtreeActive() {
        return isMounted() && subtreeActive;
    }

    /// Foreground effect lifetime closed on {@code VISIBLE -> HIDDEN} and recreated on {@code HIDDEN -> VISIBLE}.
    /// Returns {@code null} when detached or hibernated.
    public final @Nullable EffectScope activeScope() {
        return isSubtreeActive() ? activeScope : null;
    }

    /// Invoked on mount (when initially active) and on every {@code HIDDEN -> VISIBLE} transition.
    protected void onActivate(EffectScope activeScope) {}

    /// Invoked after {@link #activeScope()} closes on {@code VISIBLE -> HIDDEN} and before unmount when active.
    protected void onDeactivate() {}

    /// Registers a foreground side-effect callback executed against each {@link #activeScope()}.
    /// When this widget is already active, {@code setup} executes immediately with the current scope.
    public final Widget whenActive(Consumer<EffectScope> setup) {
        Objects.requireNonNull(setup, "setup");
        @Nullable List<Consumer<EffectScope>> list = property(ACTIVE_HOOKS);
        if (list == null) {
            list = new ArrayList<>(2);
            store(ACTIVE_HOOKS, list);
        }
        list.add(setup);
        if (isSubtreeActive() && activeScope != null) {
            setup.accept(activeScope);
        }
        return this;
    }

    /// Attaches a reusable zero-wrapper {@link WidgetDirective} directly to this widget.
    public final Widget use(WidgetDirective directive) {
        Objects.requireNonNull(directive, "directive").attach(this);
        return this;
    }

    /// Returns the logical parent widget, crossing portal boundaries back to the owning portal.
    public final @Nullable Widget logicalParent() {
        if (this instanceof MovableContent mc && mc.logicalOwner() != null) {
            return mc.logicalOwner();
        }
        return parent;
    }

    /// Runs {@link #onActivate(EffectScope)} and all registered {@link #whenActive(Consumer)} callbacks.
    final void invokeActivateHooks(EffectScope scope) {
        onActivate(scope);
        @Nullable List<Consumer<EffectScope>> list = property(ACTIVE_HOOKS);
        if (list == null) return;
        for (int i = 0; i < list.size(); i++) {
            list.get(i).accept(scope);
        }
    }

    /// Whether descendants of this widget remain active when this widget itself is active.
    protected boolean childSubtreeActive() {
        return subtreeActive;
    }

    /// Synchronizes active/hibernated lifecycle state for mounted descendants.
    protected final void syncSubtreeActivity() {
        if (isMounted()) host().syncSubtreeActivity(this);
    }

    /// Direct parent, absent for roots.
    public final @Nullable Widget parent() {
        return parent;
    }

    /// Children in retained order.
    public final @Unmodifiable List<Widget> children() {
        return children;
    }

    /// Replaces direct children before mount or queues reconciliation through the active host.
    protected final void replaceChildren(List<Widget> next) {
        Objects.requireNonNull(next, "next");
        if (children.isEmpty() && next.isEmpty()) return;
        var immutable = next.isEmpty() ? List.<Widget>of() : List.copyOf(next);
        if (mountScope == null) {
            WidgetHost.validate(this, immutable);
            for (var old : children) old.parent = null;
            children = immutable;
            for (var child : children) child.parent = this;
        } else {
            host().queue(this, () -> host().replace(this, immutable));
        }
    }

    /// Returns the subset of mounted children participating in painting, hit-testing, focus, and semantics.
    /// Defaults to all mounted children.
    public @Unmodifiable List<Widget> activeChildren() {
        return children;
    }

    /// Sets a subtree boundary for ambient transitions.
    public final Widget transactionPolicy(TransactionPolicy policy) {
        checkMutation();
        if (transactionPolicy() != Objects.requireNonNull(policy)) {
            store(WidgetAnimationSupport.TRANSACTION_POLICY, policy == TransactionPolicy.INHERIT ? null : policy);
            if (isMounted()) host().animationPolicyChanged(this);
        }
        return this;
    }

    /// Local policy before ancestor restrictions.
    public final TransactionPolicy transactionPolicy() {
        return Objects.requireNonNullElse(property(WidgetAnimationSupport.TRANSACTION_POLICY), TransactionPolicy.INHERIT);
    }

    /// Sets ({@code true}/{@code false}) or clears ({@code null} = inherit) the local animation override.
    public final Widget animationsEnabled(@Nullable Boolean enabled) {
        checkMutation();
        if (!Objects.equals(localAnimationsEnabled(), enabled)) {
            store(WidgetAnimationSupport.LOCAL_ANIMATIONS_ENABLED, enabled);
            if (isMounted()) host().animationPolicyChanged(this);
        }
        return this;
    }

    /// Convenience overload enabling or disabling animations on this widget and inheriting descendants.
    public final Widget animationsEnabled(boolean enabled) {
        return animationsEnabled(Boolean.valueOf(enabled));
    }

    /// Returns the explicit local animation override, or {@code null} when inheriting from ancestors.
    public final @Nullable Boolean localAnimationsEnabled() {
        return property(WidgetAnimationSupport.LOCAL_ANIMATIONS_ENABLED);
    }

    /// Reports whether animations are permitted for this widget, resolving the nearest
    /// widget-level or {@code MotionScope} override while always honoring
    /// {@link Environment#REDUCED_MOTION}, {@code DisplayMedium.E_PAPER}, and
    /// {@link TransactionPolicy#DISABLE_ALL}.
    public final boolean animationsEnabled() {
        Environment env = environment();
        if (env.get(Environment.REDUCED_MOTION)
                || env.get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER) {
            return false;
        }
        for (@Nullable Widget current = this; current != null; current = current.parent) {
            if (current.transactionPolicy() == TransactionPolicy.DISABLE_ALL) {
                return false;
            }
            @Nullable Boolean local = current.localAnimationsEnabled();
            if (local != null) {
                return local;
            }
            @Nullable Widget parentWidget = current.parent;
            if (parentWidget != null
                    && current.environment() != parentWidget.environment()
                    && current.environment().containsLocal(Environment.ANIMATIONS_ENABLED)) {
                return current.environment().get(Environment.ANIMATIONS_ENABLED);
            }
        }
        return env.get(Environment.ANIMATIONS_ENABLED);
    }

    /// Returns the current mutation's policy as seen by this mounted widget during a commit.
    public final @Nullable AnimationTransaction effectiveTransaction() {
        return host().effectiveTransaction(this);
    }

    /// Enables layout transitions or removes the local override with null.
    public final Widget animateLayout(@Nullable LayoutAnimationSpec spec) {
        checkMutation();
        if (!Objects.equals(layoutAnimation(), spec)) {
            store(WidgetAnimationSupport.LAYOUT_ANIMATION, spec);
            markDirty(DirtyDomain.PAINT);
            if (isMounted()) {
                for (var child : children) child.markDirty(DirtyDomain.PAINT);
            }
        }
        return this;
    }

    /// Springs to new positions, including direct children of a container.
    public final Widget animateLayout(SpringSpec spring) {
        return animateLayout(spring, LayoutAnimationMode.POSITION);
    }

    /// Springs to new geometry, including direct children of a container.
    public final Widget animateLayout(SpringSpec spring, LayoutAnimationMode mode) {
        return animateLayout(new LayoutAnimationSpec(new SpringTransition(spring), mode, this instanceof ContainerWidget));
    }

    /// Locally configured layout motion, before inheriting a parent container's settings.
    public final @Nullable LayoutAnimationSpec layoutAnimation() {
        return property(WidgetAnimationSupport.LAYOUT_ANIMATION);
    }

    /// A recycled row and its descendants cannot reuse their previous layout baseline.
    public final long layoutAnimationGeneration() {
        for (@Nullable Widget node = this; node != null; node = node.parent) {
            @Nullable var generation = node.property(WidgetAnimationSupport.ROW_GENERATION);
            if (generation != null) return generation;
        }
        return 0;
    }

    /// Configures symmetric enter and exit motion. Null removes both.
    public final Widget transition(@Nullable PresenceTransition both) {
        return transition(both, both);
    }

    /// Configures each direction independently. Null disables the corresponding direction.
    public final Widget transition(@Nullable PresenceTransition enter, @Nullable PresenceTransition exit) {
        checkMutation();
        store(WidgetAnimationSupport.ENTER, enter);
        store(WidgetAnimationSupport.EXIT, exit);
        return this;
    }

    /// Motion requested for the next mount.
    public final @Nullable PresenceTransition enterTransition() { return property(WidgetAnimationSupport.ENTER); }

    /// Motion requested for the departing snapshot.
    public final @Nullable PresenceTransition exitTransition() { return property(WidgetAnimationSupport.EXIT); }

    /// Cross-fades matching elements above enclosing clips using transaction timing.
    public final Widget sharedElement(@Nullable SharedElementKey key) {
        return sharedElement(key, null);
    }

    /// Configures an elevated cross-fade. Null keys remove the shared identity.
    public final Widget sharedElement(@Nullable SharedElementKey key, @Nullable TransitionSpec transition) {
        return sharedElement(key == null ? null : new SharedElementSpec(key, transition,
                SharedElementMode.SNAPSHOT_CROSSFADE, true));
    }

    /// Sets the matching and flight policy, or removes it with null.
    public final Widget sharedElement(@Nullable SharedElementSpec spec) {
        checkMutation();
        store(WidgetAnimationSupport.SHARED_ELEMENT, spec);
        return this;
    }

    /// Current shared-element identity and flight policy.
    public final @Nullable SharedElementSpec sharedElement() { return property(WidgetAnimationSupport.SHARED_ELEMENT); }

    /// Attaches a zero-layout scroll-driven transform track referencing {@code source}'s scroll node.
    public final Widget scrollDrivenTransform(ScrollableViewport source, @Nullable ScrollTransformSpec spec) {
        checkMutation();
        WidgetAnimationSupport.scrollDrivenTransform(this, source, spec);
        return this;
    }

    /// Attaches a zero-layout scroll-driven opacity track driven by {@code source}'s vertical scroll offset.
    public final Widget scrollDrivenOpacity(ScrollableViewport source,
                                            @Nullable Function<ScrollExpression, ScrollExpression> opacityExpr) {
        checkMutation();
        WidgetAnimationSupport.scrollDrivenOpacity(this, source, opacityExpr);
        return this;
    }

    /// Replaces the visual transform without affecting layout. Null removes it.
    public final void animateTransform(@Nullable CompositionTrack transform) {
        checkMutation();
        @Nullable var animation = property(WidgetAnimationSupport.ANIMATION);
        WidgetAnimationSupport.updateAnimation(this, transform, animation == null ? null : animation.opacityTrack(),
                animation == null ? null : animation.clipTrack());
        markDirty(DirtyDomain.PAINT);
    }

    /// Replaces the outer alpha multiplier with an independent opacity or scroll-opacity track. Null removes it.
    public final void animateOpacity(@Nullable CompositionTrack opacity) {
        checkMutation();
        @Nullable var animation = property(WidgetAnimationSupport.ANIMATION);
        WidgetAnimationSupport.updateAnimation(this, animation == null ? null : animation.transformTrack(), opacity,
                animation == null ? null : animation.clipTrack());
        markDirty(DirtyDomain.PAINT);
    }

    /// Clips the transformed widget and its hit region in parent coordinates. Null removes the clip.
    public final void animateClip(@Nullable MotionClipTrack clip) {
        checkMutation();
        @Nullable var animation = property(WidgetAnimationSupport.ANIMATION);
        WidgetAnimationSupport.updateAnimation(this, animation == null ? null : animation.transformTrack(),
                animation == null ? null : animation.opacityTrack(), clip);
        markDirty(DirtyDomain.PAINT);
    }

    /// Supplies skin-specific visual motion in parent coordinates.
    protected @Nullable CompositionBinding compositionBinding(Rect bounds, long nowNanos) {
        return null;
    }

    static {
        org.glavo.oruto.core.internal.CoreInternalAccess.registerWidgetInternals(
                new org.glavo.oruto.core.internal.CoreInternalAccess.WidgetInternals() {
                    @Override
                    public @Nullable CompositionBinding projectedComposition(Widget widget, Rect bounds, long nowNanos) {
                        return WidgetAnimationSupport.projectedComposition(widget, bounds, nowNanos);
                    }

                    @Override
                    public long styleOpacitySlot(Widget widget) {
                        return WidgetStyleSupport.styleSlot(widget, WidgetStyleSupport.STYLE_OPACITY);
                    }

                    @Override
                    public void paintOverlayPainters(Widget widget, org.glavo.oruto.scene.Canvas canvas, Rect localBounds) {
                        @Nullable List<OverlayPainter> list = widget.property(OVERLAY_PAINTERS);
                        if (list == null) return;
                        for (int i = 0; i < list.size(); i++) {
                            list.get(i).paintOverlay(canvas, localBounds);
                        }
                    }

                    @Override
                    public void deliverPointer(Widget widget, RoutedEventContext<PointerEvent> context) {
                        WidgetInputSupport.deliver(widget, WidgetInputSupport.POINTER, context);
                    }

                    @Override
                    public void deliverKey(Widget widget, RoutedEventContext<KeyEvent> context) {
                        WidgetInputSupport.deliver(widget, WidgetInputSupport.KEYBOARD, context);
                    }

                    @Override
                    public void deliverPointerObserved(Widget widget, RoutedEventContext<PointerEvent> context) {
                        WidgetInputSupport.deliverObserved(widget, WidgetInputSupport.POINTER_OBSERVED, context);
                    }

                    @Override
                    public void deliverKeyObserved(Widget widget, RoutedEventContext<KeyEvent> context) {
                        WidgetInputSupport.deliverObserved(widget, WidgetInputSupport.KEYBOARD_OBSERVED, context);
                    }

                    @Override
                    public boolean hasEventListener(Widget widget, org.glavo.oruto.core.input.EventRouteKind kind,
                                                    EventPhase phase, boolean observing) {
                        return WidgetInputSupport.hasEventListener(widget, kind, phase, observing);
                    }
                });
    }

    /// Inherited snapshot. Mounted bindings observe changes to the root environment.
    public final Environment environment() {
        if (mountScope != null) host().environmentRevision.get();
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
            if (isMounted()) host().markHitGeometryDirty();
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Built-in declarations below the theme and any application style.
    protected StyleSheet defaultStyle() {
        return StyleSheet.EMPTY;
    }

    /// State conditions for a part without independent interactions.
    protected int effectivePartPseudoStateMask(PartId part) {
        return pseudoStateMask;
    }

    /// Whether this identity participates in the last part cascade.
    protected final boolean hasStyledPart(PartId part) {
        @Nullable var style = property(RESOLVER);
        return style != null && style.hasPart(part);
    }

    /// Whether this key overrides the part's skin fallback.
    public final boolean hasPartStyle(PartId part, StyleKey<?> key) {
        @Nullable var style = property(RESOLVER);
        return style != null && style.hasPartValue(part, key);
    }

    /// Presented part value, or null when the skin supplies it.
    public final <T> @Nullable T partPresentedOrNull(PartId part, StyleKey<T> key) {
        @Nullable var style = property(RESOLVER);
        return style == null ? null : style.partPresentedOrNull(part, key);
    }

    /// Target part value, or null when the skin supplies it.
    public final <T> @Nullable T partTargetOrNull(PartId part, StyleKey<T> key) {
        @Nullable var style = property(RESOLVER);
        return style == null ? null : style.partTargetOrNull(part, key);
    }

    /// Explicit part cursors precede widget-level pointer feedback.
    public final CursorShape cursorShape(@Nullable PartId part, boolean disabled, boolean captured) {
        @Nullable var cursor = part == null ? null : partPresentedOrNull(part, StyleKey.CURSOR);
        return cursor == null ? cursorShape(disabled, captured) : cursor;
    }

    /// Runs an animation transaction on this mount's writer.
    public final void withAnimation(AnimationTransaction transaction, Runnable body) {
        runtime().withAnimation(transaction, body);
    }

    /// Batches mutations using a transition.
    public final void withAnimation(TransitionSpec spec, Runnable body) {
        runtime().withAnimation(spec, body);
    }

    /// Batches mutations using a spring.
    public final void withAnimation(SpringSpec spring, Runnable body) {
        runtime().withAnimation(spring, body);
    }

    /// Snaps affected style and layout transitions in this batch.
    public final void withoutAnimation(Runnable body) {
        runtime().withoutAnimation(body);
    }

    /// Resolves part-specific feedback without overriding application declarations.
    public final CursorShape cursorShape(boolean disabled, boolean captured) {
        return WidgetStyleSupport.cursorShape(this, disabled, captured);
    }

    /// Returns the local declarations without defaults or inherited values.
    public final StyleSheet localStyle() {
        return Objects.requireNonNullElse(property(SHEET), StyleSheet.EMPTY);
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

    /// Stable identity of the mounted widget's style transform.
    public final long styleTransformSlot() { return WidgetStyleSupport.styleSlot(this, WidgetStyleSupport.STYLE_TRANSFORM); }

    /// Whether the current style has any visual transform declarations.
    public final boolean hasTransformStyle() {
        @Nullable var style = property(RESOLVER);
        return style != null && style.hasTransformStyle();
    }

    /// Returns an independently sampled style transition while its descriptor is retained.
    public final @Nullable ScalarMotion offloadedMotion(StyleKey<Float> key) {
        return WidgetStyleSupport.offloadedMotion(this, key);
    }

    /// Current animated presentation.
    public final <T> T presented(StyleKey<T> key) {
        @Nullable StyleResolver style = property(RESOLVER);
        return style == null ? key.defaultValue() : style.presented(key);
    }

    /// Whether a local, theme, or forced-colors rule overrides the default for this key.
    public final boolean overridesStyle(StyleKey<?> key) {
        @Nullable StyleResolver style = property(RESOLVER);
        return style != null && style.overridesDefault(key);
    }

    /// Selects how this widget participates in geometric hit testing.
    public final Widget hitTestPolicy(HitTestPolicy policy) {
        return setProperty(WidgetInputSupport.POLICY, Objects.requireNonNull(policy));
    }

    /// Containers are transparent to input until a target registration is present.
    public final HitTestPolicy hitTestPolicy() {
        return WidgetInputSupport.hitTestPolicy(this);
    }

    /// Enables a minimum 44 dp target for direct touch.
    public final Widget touchSlopEnabled(boolean enabled) {
        return setProperty(WidgetInputSupport.SLOP, enabled ? Boolean.TRUE : null);
    }

    /// Whether the widget itself accepts expanded touch hits.
    public final boolean touchSlopEnabled() {
        return Boolean.TRUE.equals(property(WidgetInputSupport.SLOP));
    }

    /// Sets an immutable non-rectangular hit mask evaluated in local bounds coordinates.
    public final Widget hitShape(@Nullable HitShape shape) {
        return setProperty(WidgetInputSupport.HIT_SHAPE, shape);
    }

    /// Returns the optional local {@link HitShape}, or {@code null} for rectangular bounds.
    public final @Nullable HitShape hitShape() {
        return property(WidgetInputSupport.HIT_SHAPE);
    }

    /// Sets device-agnostic outward logical hit expansion (null or zero clears expansion).
    public final Widget hitInsets(@Nullable Insets expansion) {
        return setProperty(WidgetInputSupport.HIT_INSETS, expansion == null || expansion.isZero() ? null : expansion);
    }

    /// Sets uniform device-agnostic outward logical hit expansion on all four edges.
    public final Widget hitInsets(float all) {
        return hitInsets(Insets.all(all));
    }

    /// Returns the optional outward logical {@link Insets}, or {@code null}.
    public final @Nullable Insets hitInsets() {
        return property(WidgetInputSupport.HIT_INSETS);
    }

    /// Enables or disables interaction for this subtree.
    public final Widget disabled(boolean disabled) {
        return setPseudoState(PseudoState.DISABLED, disabled);
    }

    /// Local disabled state. Hit testing also accounts for ancestors.
    public final boolean isDisabled() {
        return (pseudoStateMask & PseudoState.DISABLED.mask()) != 0;
    }

    /// Enables whole-widget focus independently of focusable subparts.
    public final Widget focusable(boolean enabled) {
        return setProperty(WidgetFocusSupport.FOCUSABLE, enabled ? Boolean.TRUE : null);
    }

    /// Whether this widget itself can receive focus.
    public final boolean isFocusable() {
        return Boolean.TRUE.equals(property(WidgetFocusSupport.FOCUSABLE));
    }

    /// Configures sequential traversal and optional focus containment.
    public final Widget focusScope(FocusScopeConfig config) {
        return setProperty(WidgetFocusSupport.FOCUS_SCOPE, Objects.requireNonNull(config));
    }

    /// Local navigation policy.
    public final FocusScopeConfig focusScope() {
        return Objects.requireNonNullElse(property(WidgetFocusSupport.FOCUS_SCOPE), FocusScopeConfig.DEFAULT);
    }

    /// Assigns or clears the declarative device-navigation group on this widget's {@link FocusScopeConfig}.
    public final Widget navigationGroup(@Nullable NavigationGroupId group) {
        return focusScope(focusScope().withNavigationGroup(group));
    }

    /// Returns the local navigation group assigned directly to this widget, or {@code null}.
    public final @Nullable NavigationGroupId navigationGroup() {
        return focusScope().navigationGroup();
    }

    /// Sets the inheritable {@link FocusPolicy} on this widget's {@link FocusScopeConfig}.
    public final Widget focusPolicy(FocusPolicy policy) {
        return focusScope(focusScope().withFocusPolicy(policy));
    }

    /// Returns the local {@link FocusPolicy} assigned directly to this widget.
    public final FocusPolicy focusPolicy() {
        return focusScope().focusPolicy();
    }

    /// Supplies an automation identifier independent of the accessible name.
    public final Widget testTag(String tag) {
        return setProperty(TAG, Objects.requireNonNull(tag));
    }

    /// Optional automation identifier.
    public final @Nullable String testTag() {
        return property(TAG);
    }

    /// Overrides the default accessible name, or clears the override when given null.
    public final Widget semanticName(@Nullable String name) {
        return setProperty(NAME, name);
    }

    /// Optional explicit accessible name.
    public @Nullable String semanticName() {
        return property(NAME);
    }

    /// Returns the widget-level semantic override snapshot, or {@link SemanticProperties#EMPTY}.
    public final SemanticProperties semanticProperties() {
        return WidgetSemanticsSupport.get(this);
    }

    /// Overrides the semantic role without subclassing {@link #semanticRole()}.
    public final Widget semanticRole(@Nullable SemanticRole role) {
        return WidgetSemanticsSupport.role(this, role);
    }

    /// Sets or clears the secondary accessible description or state description.
    public final Widget semanticDescription(@Nullable String description) {
        return WidgetSemanticsSupport.description(this, description);
    }

    /// Forces specific semantic flag bits on and clears others.
    public final Widget semanticFlagsOverride(int setFlags, int clearFlags) {
        return WidgetSemanticsSupport.flagsOverride(this, setFlags, clearFlags);
    }

    /// Installs or clears a reactive supplier contributing semantic flag bits.
    public final Widget semanticFlagsSupplier(@Nullable IntSupplier supplier) {
        return WidgetSemanticsSupport.flagsSupplier(this, supplier);
    }

    /// Tracks reactive dependencies within {@code scope} and marks semantics dirty in the same commit.
    public final void watchSemantics(EffectScope scope, Runnable reader) {
        WidgetSemanticsSupport.watchSemantics(this, scope, reader);
    }

    /// Configures descendant merging or clearing behavior in the accessibility tree.
    public final Widget semanticMergePolicy(SemanticMergePolicy policy) {
        return WidgetSemanticsSupport.mergePolicy(this, policy);
    }

    /// Merges non-boundary descendant semantics into this node while preserving interactive children.
    public final Widget mergeSemantics() {
        return WidgetSemanticsSupport.mergePolicy(this, SemanticMergePolicy.MERGE_DESCENDANTS);
    }

    /// Clears descendant semantic nodes so only this node's explicit properties and actions are exposed.
    public final Widget clearAndSetSemantics() {
        return WidgetSemanticsSupport.mergePolicy(this, SemanticMergePolicy.CLEAR_AND_SET);
    }

    /// Clears descendant semantic nodes and replaces this node's accessible name.
    public final Widget clearAndSetSemantics(String name) {
        semanticName(Objects.requireNonNull(name, "name"));
        return WidgetSemanticsSupport.mergePolicy(this, SemanticMergePolicy.CLEAR_AND_SET);
    }

    /// Hides or reveals this subtree in the merged accessibility tree as decorative content.
    public final Widget semanticInvisible(boolean hidden) {
        return WidgetSemanticsSupport.invisible(this, hidden);
    }

    /// Registers or replaces a widget-level handler for a standard semantic action.
    public final Widget onSemanticAction(SemanticAction action, SemanticActionHandler handler) {
        return WidgetSemanticsSupport.onAction(this, action, handler);
    }

    /// Registers or replaces a parameterless widget-level semantic action handler returning {@code true}.
    public final Widget onSemanticAction(SemanticAction action, Runnable handler) {
        Objects.requireNonNull(handler, "handler");
        return WidgetSemanticsSupport.onAction(this, action, (_, _) -> {
            handler.run();
            return true;
        });
    }

    /// Suppresses a standard semantic action on this widget.
    public final Widget clearSemanticAction(SemanticAction action) {
        return WidgetSemanticsSupport.clearAction(this, action);
    }

    /// Registers or replaces an always-enabled custom semantic action.
    public final Widget customSemanticAction(String id, String label, Runnable action) {
        return WidgetSemanticsSupport.customAction(this, id, label, null, action);
    }

    /// Registers or replaces a custom semantic action with an optional dynamic enabled predicate.
    public final Widget customSemanticAction(String id, String label,
                                             @Nullable BooleanSupplier enabled, Runnable action) {
        return WidgetSemanticsSupport.customAction(this, id, label, enabled, action);
    }

    /// Removes a previously registered custom semantic action, if present.
    public final Widget removeCustomSemanticAction(String id) {
        return WidgetSemanticsSupport.removeCustomAction(this, id);
    }

    /// Registers a recycle hook invoked when a virtualized viewport rebinds this widget's slot.
    public final Widget onSlotRecycle(Runnable resetAction) {
        return WidgetSemanticsSupport.onSlotRecycle(this, resetAction);
    }

    /// Sparse property holding optional hover-interaction callbacks notified by pointer hover routing.
    private static final PropertyKey<ArrayList<java.util.function.BiConsumer<@Nullable PartId, Boolean>>> HOVER_INTERACTION_HOOKS =
            new PropertyKey<>();

    /// Registers a callback invoked directly when physical hover enters or exits this widget or a sub-part.
    public final Widget onHoverInteraction(java.util.function.BiConsumer<@Nullable PartId, Boolean> listener) {
        Objects.requireNonNull(listener, "listener");
        @Nullable var hooks = property(HOVER_INTERACTION_HOOKS);
        if (hooks == null) {
            hooks = new ArrayList<>(1);
            store(HOVER_INTERACTION_HOOKS, hooks);
        }
        hooks.add(listener);
        return this;
    }

    /// Notifies hover-interaction listeners without synthesizing OS pointer events into {@code onPointer}.
    public void notifyHoverInteraction(@Nullable PartId part, boolean entered) {
        @Nullable var hooks = property(HOVER_INTERACTION_HOOKS);
        if (hooks == null || hooks.isEmpty()) return;
        for (int i = 0; i < hooks.size(); i++) {
            hooks.get(i).accept(part, entered);
        }
    }

    /// Installs or clears a four-phase {@link NestedScrollConnection} observed by descendant scroll viewports.
    public final Widget nestedScrollConnection(@Nullable NestedScrollConnection connection) {
        return setProperty(NESTED_SCROLL_CONNECTION, connection);
    }

    /// Returns this widget's installed {@link NestedScrollConnection}, or {@code null} when absent.
    public final @Nullable NestedScrollConnection nestedScrollConnection() {
        return property(NESTED_SCROLL_CONNECTION);
    }

    /// Registers an additive overlay painter rendered above this widget's children without wrapper nodes.
    public final Subscription addOverlayPainter(OverlayPainter painter) {
        Objects.requireNonNull(painter, "painter");
        @Nullable List<OverlayPainter> list = property(OVERLAY_PAINTERS);
        if (list == null) {
            list = new ArrayList<>(2);
            store(OVERLAY_PAINTERS, list);
        }
        list.add(painter);
        markOverlayPaintDirty();
        boolean[] active = {true};
        return () -> {
            if (!active[0]) return;
            active[0] = false;
            @Nullable List<OverlayPainter> current = property(OVERLAY_PAINTERS);
            if (current != null && current.remove(painter)) {
                markOverlayPaintDirty();
            }
        };
    }

    /// Invalidates paint immediately in interactive phases, skipping redundant marks during structural commit.
    private void markOverlayPaintDirty() {
        if (!isMounted()) return;
        var phase = runtime().currentPhase();
        if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS) {
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Reports whether any additive overlay painters are attached to this widget.
    public final boolean hasOverlayPainters() {
        @Nullable List<OverlayPainter> list = property(OVERLAY_PAINTERS);
        return list != null && !list.isEmpty();
    }

    /// Invokes every recycle hook registered on this node.
    final void invokeSlotRecycleHooks() {
        WidgetSemanticsSupport.invokeSlotRecycleHooks(this);
    }

    /// Requests redaction of the semantic value.
    public final Widget sensitive(boolean sensitive) {
        return setProperty(SENSITIVE, sensitive ? Boolean.TRUE : null);
    }

    /// Whether semantic data requires redaction.
    public final boolean isSensitive() {
        return Boolean.TRUE.equals(property(SENSITIVE));
    }

    /// Opts this widget out of inherited placeholder and privacy redaction.
    public final Widget unredacted(boolean enabled) {
        checkMutation();
        boolean current = isUnredacted();
        if (current != enabled) {
            setProperty(UNREDACTED, enabled ? Boolean.TRUE : null);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Reports whether this widget opts out of inherited redaction.
    public final boolean isUnredacted() {
        return Boolean.TRUE.equals(property(UNREDACTED));
    }

    /// Attaches or removes a typed contextual value surfaced along the active focus chain.
    public final <T> Widget focusedValue(FocusedValueKey<T> key, @Nullable T value) {
        return WidgetFocusSupport.focusedValue(this, key, value);
    }

    /// Reads a focused value attached directly to this widget without walking ancestors.
    public final <T> @Nullable T localFocusedValue(FocusedValueKey<T> key) {
        return WidgetFocusSupport.localFocusedValue(this, key);
    }

    /// Returns a read-only view of this widget's local focused-value bindings.
    public final @UnmodifiableView Map<FocusedValueKey<?>, Object> localFocusedValuesMap() {
        return WidgetFocusSupport.localFocusedValuesMap(this);
    }

    /// Installs or clears a handler invoked during bubbling {@link #bringIntoView} traversal.
    public final Widget onBringIntoView(@Nullable Consumer<BringIntoViewEvent> handler) {
        return WidgetBringIntoViewSupport.onBringIntoView(this, handler);
    }

    /// Bubbles a minimal animated reveal request from this widget up the tree.
    public final void bringIntoView() {
        bringIntoView(BringIntoViewOptions.MINIMAL);
    }

    /// Bubbles a reveal request with {@code options} from this widget up the tree.
    /// If layout geometry is not yet available, defers once until after the next commit.
    public final void bringIntoView(BringIntoViewOptions options) {
        Objects.requireNonNull(options, "options");
        WidgetBringIntoViewSupport.dispatchBringIntoView(this, options, true);
    }

    /// Bubbles a reveal request with an optional unobscured viewport rectangle in root/window coordinates.
    public final void bringIntoView(BringIntoViewOptions options, @Nullable Rect unobscuredViewportInRoot) {
        Objects.requireNonNull(options, "options");
        WidgetBringIntoViewSupport.dispatchBringIntoView(this, options, unobscuredViewportInRoot, true);
    }

    /// Returns this widget's logical bounding rectangle in root/window coordinates, or {@code null} before layout.
    public final @Nullable Rect boundsInRoot() {
        return WidgetBringIntoViewSupport.boundsInRoot(this);
    }

    /// Marks whether this widget explicitly opts into automatic input-pane avoidance when focused.
    public final Widget avoidInputPane(boolean enabled) {
        checkMutation();
        store(WidgetBringIntoViewSupport.AVOID_INPUT_PANE, enabled ? Boolean.TRUE : null);
        return this;
    }

    /// Reports whether this widget explicitly opted into automatic input-pane avoidance.
    public final boolean avoidsInputPane() {
        return Boolean.TRUE.equals(property(WidgetBringIntoViewSupport.AVOID_INPUT_PANE));
    }

    /// Registers or clears an opt-in callback notified after commit when clipped visibility changes.
    public final Widget onEffectiveViewportChanged(@Nullable Consumer<EffectiveViewport> listener) {
        return WidgetBringIntoViewSupport.onEffectiveViewportChanged(this, listener);
    }

    /// Returns a lazily created reactive signal tracking this widget's effective viewport.
    public final ReadableSignal<EffectiveViewport> effectiveViewportSignal() {
        return WidgetBringIntoViewSupport.effectiveViewportSignal(this);
    }

    /// Reports whether this widget has an active effective-viewport listener or signal.
    public final boolean hasEffectiveViewportObserver() {
        return effectiveViewportListener() != null || localEffectiveViewportSignal() != null;
    }

    /// Returns the attached effective-viewport listener, if any.
    public final @Nullable Consumer<EffectiveViewport> effectiveViewportListener() {
        return property(WidgetBringIntoViewSupport.EFFECTIVE_VIEWPORT_LISTENER);
    }

    /// Returns the lazily created effective-viewport signal, if any.
    public final @Nullable Signal<EffectiveViewport> localEffectiveViewportSignal() {
        return property(WidgetBringIntoViewSupport.EFFECTIVE_VIEWPORT_SIGNAL);
    }

    /// Attaches a single-source {@link KeyboardAccelerator} binding to this widget.
    public final Widget accelerator(KeyboardAccelerator accelerator, Runnable action) {
        return accelerator(accelerator, null, action);
    }

    /// Attaches a single-source {@link KeyboardAccelerator} binding with an optional enabled predicate.
    public final Widget accelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled, Runnable action) {
        return accelerator(accelerator, enabled, action, null);
    }

    /// Attaches a single-source {@link KeyboardAccelerator} binding with an optional enabled predicate and label.
    public final Widget accelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                                    Runnable action, @Nullable String description) {
        return WidgetShortcutSupport.accelerator(this, accelerator, enabled, action, description);
    }

    /// Attaches a platform-aware {@link StandardShortcut} resolved dynamically from {@link Environment#SHORTCUT_PLATFORM}.
    public final Widget standardShortcut(StandardShortcut shortcut, Runnable action) {
        return standardShortcut(shortcut, null, action, null);
    }

    /// Attaches a conditionally enabled platform-aware {@link StandardShortcut} binding.
    public final Widget standardShortcut(StandardShortcut shortcut, @Nullable BooleanSupplier enabled, Runnable action) {
        return standardShortcut(shortcut, enabled, action, null);
    }

    /// Attaches a conditionally enabled platform-aware {@link StandardShortcut} with an optional prefix-hint label.
    public final Widget standardShortcut(StandardShortcut shortcut, @Nullable BooleanSupplier enabled,
                                         Runnable action, @Nullable String description) {
        return WidgetShortcutSupport.standardShortcut(this, shortcut, enabled, action, description);
    }

    /// Returns all {@link KeyboardAccelerator} declarations attached to this widget, resolving standard shortcuts
    /// against {@link Environment#SHORTCUT_PLATFORM}.
    public final @Unmodifiable List<KeyboardAccelerator> accelerators() {
        return WidgetShortcutSupport.accelerators(this);
    }

    /// Returns all active accelerator bindings including platform-resolved {@link StandardShortcut} entries.
    public final @Unmodifiable List<AcceleratorBinding> acceleratorBindings() {
        return WidgetShortcutSupport.acceleratorBindings(this);
    }

    /// Reports whether this widget owns any explicit or standard keyboard accelerator bindings.
    public final boolean hasAccelerators() {
        return WidgetShortcutSupport.hasAccelerators(this);
    }

    /// Assigns or clears a `1..3` character ASCII access-key mnemonic for KeyTip discovery.
    public final Widget accessKey(@Nullable String sequence) {
        return WidgetShortcutSupport.accessKey(this, sequence);
    }

    /// Returns the normalized access-key mnemonic, if any.
    public final @Nullable String accessKey() {
        return property(WidgetShortcutSupport.ACCESS_KEY);
    }

    /// Marks or unmarks this widget as a nested access-key scope boundary.
    public final Widget accessKeyScope(boolean isScope) {
        return WidgetShortcutSupport.accessKeyScope(this, isScope);
    }

    /// Reports whether this widget defines a nested access-key scope.
    public final boolean isAccessKeyScope() {
        return Boolean.TRUE.equals(property(WidgetShortcutSupport.ACCESS_KEY_SCOPE));
    }

    /// Registers a handler allowing this widget to preempt window-scoped accelerators when it or a descendant has focus.
    public final Widget onShortcutOverride(@Nullable Consumer<ShortcutOverrideEvent> handler) {
        return WidgetShortcutSupport.onShortcutOverride(this, handler);
    }

    /// Returns this widget's shortcut-override handler, if registered.
    public final @Nullable Consumer<ShortcutOverrideEvent> shortcutOverrideHandler() {
        return property(WidgetShortcutSupport.SHORTCUT_OVERRIDE);
    }

    /// Installs or clears the callback invoked when this widget's access key is triggered.
    public final Widget onAccessKeyInvoked(@Nullable Runnable handler) {
        return WidgetShortcutSupport.onAccessKeyInvoked(this, handler);
    }

    /// Activates this widget via its access-key handler, falling back to keyboard focus when focusable.
    public void invokeAccessKey() {
        WidgetShortcutSupport.invokeAccessKey(this);
    }

    /// Adds a recognizer by identity for subsequent presses.
    public final Widget addGestureRecognizer(GestureRecognizer recognizer) {
        return WidgetInputSupport.addGestureRecognizer(this, recognizer);
    }

    /// Removes a registration by identity without cancelling already enrolled entries.
    public final Widget removeGestureRecognizer(GestureRecognizer recognizer) {
        return WidgetInputSupport.removeGestureRecognizer(this, recognizer);
    }

    /// Snapshot of recognizers in registration order.
    public final @Unmodifiable List<GestureRecognizer> gestureRecognizers() {
        return WidgetInputSupport.gestureRecognizers(this);
    }

    /// Whether this widget has any recognizers for future presses.
    public final boolean hasGestureRecognizers() {
        return property(WidgetInputSupport.RECOGNIZERS) != null;
    }

    /// Receives borrowed pointer cursors in registration order.
    public final Widget onPointer(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        return WidgetInputSupport.onPointer(this, phase, listener);
    }

    /// Receives borrowed key cursors in registration order.
    public final Widget onKey(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        return WidgetInputSupport.listen(this, WidgetInputSupport.KEYBOARD, phase, listener);
    }

    /// Returns whether this widget has any read-only post-route event observers registered.
    public final boolean hasObservedListeners() {
        return hasObservedListeners;
    }

    /// Registers a read-only post-route pointer observer invoked even when propagation was stopped.
    public final Widget onPointerObserved(Consumer<RoutedEventContext<PointerEvent>> listener) {
        return WidgetInputSupport.listenObserved(this, WidgetInputSupport.POINTER_OBSERVED, listener);
    }

    /// Registers a read-only post-route key observer invoked even when propagation was stopped.
    public final Widget onKeyObserved(Consumer<RoutedEventContext<KeyEvent>> listener) {
        return WidgetInputSupport.listenObserved(this, WidgetInputSupport.KEYBOARD_OBSERVED, listener);
    }

    /// Registers a read-only post-route navigation observer invoked even when propagation was stopped.
    public final Widget onNavigationObserved(Consumer<RoutedEventContext<UINavigationEvent>> listener) {
        return WidgetInputSupport.listenObserved(this, WidgetInputSupport.NAVIGATION_OBSERVED, listener);
    }

    /// Delivers a read-only post-route navigation cursor at this node.
    public final void deliverNavigationObserved(RoutedEventContext<UINavigationEvent> context) {
        WidgetInputSupport.deliverObserved(this, WidgetInputSupport.NAVIGATION_OBSERVED, context);
    }

    /// Focus restoration is private to the host's retirement path.
    final void restoreFocus(boolean visible) {
        pseudoStateMask |= PseudoState.FOCUSED.mask();
        if (visible) pseudoStateMask |= PseudoState.FOCUS_VISIBLE.mask();
        else pseudoStateMask &= ~PseudoState.FOCUS_VISIBLE.mask();
    }

    /// Clears transient interaction pseudo-states while preserving focus handles across hibernation.
    final void clearTransientInteraction() {
        pseudoStateMask &= ~(PseudoState.FOCUS_WITHIN.mask() | PseudoState.FOCUSED.mask() | PseudoState.FOCUS_VISIBLE.mask()
                | PseudoState.HOVERED.mask() | PseudoState.PRESSED.mask() | PseudoState.EDITED.mask());
    }

    /// Clears states belonging only to the retired generation.
    final void resetInteraction() {
        WidgetFocusSupport.releaseHandle(this);
        clearTransientInteraction();
    }

    /// Toggles one pseudo state and schedules resolution on a change.
    public final Widget setPseudoState(PseudoState state, boolean active) {
        checkMutation();
        if (updatePseudoState(state, active)) {
            onPseudoStateChanged(state, active);
            markDirty(DirtyDomain.STYLE);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Subclass hook invoked when a whole-widget pseudo-state flag transitions.
    protected void onPseudoStateChanged(PseudoState state, boolean active) {}

    /// Updates the shared state mask for explicit setters and mount bindings.
    private boolean updatePseudoState(PseudoState state, boolean active) {
        int updated = active ? pseudoStateMask | state.mask() : pseudoStateMask & ~state.mask();
        if (updated == pseudoStateMask) return false;
        pseudoStateMask = updated;
        if (state == PseudoState.DISABLED) markHitGeometryDirty();
        return true;
    }

    /// Invalidates one domain within the phase's mutation policy.
    public final void markDirty(DirtyDomain domain) {
        if (domain == DirtyDomain.PAINT || domain == DirtyDomain.LAYOUT || domain == DirtyDomain.STYLE) {
            markFullPaintInvalidated();
        }
        markDirtyRaw(domain);
    }

    /// Notifies the host (or detached dirty mask) without clearing accumulated partial paint hints.
    void markDirtyRaw(DirtyDomain domain) {
        if (mountScope != null) host().invalidate(this, domain);
        else dirtyMask |= domain.mask();
    }

    /// Marks the pending paint hint as full and notifies subclasses (such as {@code Control}).
    final void markFullPaintInvalidated() {
        WidgetPaintHintSupport.markFullPaintInvalidated(this);
    }

    /// Subclass hook invoked whenever a full paint/layout/style invalidation occurs.
    protected void onFullPaintInvalidated() {}

    /// Records a partial widget-local paint invalidation hint and schedules a paint commit.
    /// Authoritative screen damage is still computed by {@code SceneDamage} across immutable scenes.
    protected final void invalidatePaint(Rect localBounds) {
        WidgetPaintHintSupport.invalidatePaint(this, localBounds);
    }

    /// Schedules a paint commit strictly for partial sub-part invalidation without marking full paint dirty.
    protected final void schedulePartialPaint() {
        markDirtyRaw(DirtyDomain.PAINT);
    }

    /// Returns accumulated local paint invalidation hints, or {@code null} when a full repaint is required.
    protected final @Nullable DamageRegion pendingPaintHint() {
        return WidgetPaintHintSupport.pendingPaintHint(this);
    }

    /// Clears pending partial paint hints after a projection pass completes.
    protected final void clearPaintHint() {
        WidgetPaintHintSupport.clearPaintHint(this);
    }

    /// Finds the current writer directly from this mount.
    final WidgetHost host() {
        @Nullable WidgetHost host = this.host;
        if (host == null) throw new IllegalStateException("Detached tree");
        host.checkThread();
        return host;
    }

    /// Detached descriptions can be configured while building.
    /// Returns this retained widget for single-site mounting.
    @Override public final Widget materialize() {
        return this;
    }

    /// Rejects configuration calls attempted after this widget has been attached to a parent or mounted.
    protected final void checkBeforeMount() {
        if (mountScope != null || parent != null) {
            throw new IllegalStateException("Must be configured before mount");
        }
    }

    /// Registers a dynamic property binder invoked with this widget's {@link EffectScope} on every mount.
    public final void attachMountEffect(Consumer<EffectScope> binder) {
        Objects.requireNonNull(binder, "binder");
        @Nullable List<Consumer<EffectScope>> list = property(MOUNT_EFFECTS);
        if (list == null) {
            list = new ArrayList<>(2);
            store(MOUNT_EFFECTS, list);
        }
        list.add(binder);
        if (mountScope != null) {
            binder.accept(mountScope);
        }
    }

    /// Registers a value with the enclosing {@link Environment#SAVEABLE_STATE_REGISTRY} (if present).
    /// Consumes any saved snapshot on mount before invoking {@code restorer}, and registers a read-only
    /// provider tied to this widget's mount scope. Zero overhead when no registry is installed.
    public final <T, S> Widget registerSaveable(
            String key,
            org.glavo.oruto.core.saveable.StateSaver<T, S> saver,
            Supplier<T> reader,
            Consumer<T> restorer
    ) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(saver, "saver");
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(restorer, "restorer");
        attachMountEffect(scope -> {
            @Nullable var registry = environment().get(Environment.SAVEABLE_STATE_REGISTRY);
            if (registry == null) return;
            @Nullable S saved = registry.consumeRestored(key, saver.snapshotType());
            if (saved != null) {
                @Nullable T value = saver.restore(saved);
                if (value != null) restorer.accept(value);
            }
            registry.registerProvider(scope, key, () -> saver.save(reader.get()));
        });
        return this;
    }

    /// Runs all registered dynamic property binders against the newly created mount scope.
    final void bindMountEffects(EffectScope scope) {
        @Nullable List<Consumer<EffectScope>> list = property(MOUNT_EFFECTS);
        if (list == null) return;
        for (int i = 0; i < list.size(); i++) {
            list.get(i).accept(scope);
        }
    }

    /// Rejects mounted widget mutations from the wrong thread or a read-only commit phase.
    protected final void checkMutation() {
        if (mountScope != null) host().checkExternalMutation();
    }

    /// Initializes static children, registers effects or builds the component once.
    void attach() {
        onMount();
    }

    /// Registers bindings for this mount only.
    protected void onMount() {}

    /// Current single-writer host. Requires a mounted widget.
    public final UIRuntime runtime() {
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

    /// Binds a model state during mount, in time for the same commit's style phase.
    protected final void watchPseudoState(PseudoState state, BooleanSupplier value) {
        var owner = host();
        owner.checkBinding(this);
        mountScope().effect(() -> owner.modelChanged(this, updatePseudoState(state, value.getAsBoolean())));
    }

    /// Schedules paint and semantic updates when a tracked input changes.
    protected final void watchPaint(Runnable effect) {
        watchPaintChange(() -> {
            effect.run();
            return true;
        });
    }

    /// Tracks a paint-and-semantics binding while suppressing equal outputs.
    protected final void watchPaintChange(BooleanSupplier changed) {
        var owner = host();
        owner.checkBinding(this);
        mountScope().effect(() -> {
            if (changed.getAsBoolean()) owner.paintChanged(this);
        });
    }

    /// Registers a mount-scoped effect whose initial run and invalidations flush in Phase 8 ({@code POST_COMMIT_EFFECTS}).
    protected final Subscription postEffect(Runnable fn) {
        Objects.requireNonNull(fn, "fn");
        return PostCommitEffects.schedule(runtime(), mountScope(), mountGuard(), post -> post.effect(fn));
    }

    /// Registers a mount-scoped per-run cleanup effect flushing in Phase 8 ({@code POST_COMMIT_EFFECTS}).
    protected final Subscription postEffect(Consumer<EffectScope> fn) {
        Objects.requireNonNull(fn, "fn");
        return PostCommitEffects.schedule(runtime(), mountScope(), mountGuard(), post -> post.effect(fn));
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} in Phase 8 on distinct changes.
    protected final <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback) {
        return postWatch(source, callback, WatchOptions.DEFAULT);
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} in Phase 8 on distinct changes.
    protected final <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, WatchOptions.DEFAULT);
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} in Phase 8.
    protected final <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(callback, "callback");
        Objects.requireNonNull(options, "options");
        return PostCommitEffects.schedule(runtime(), mountScope(), mountGuard(),
                post -> post.watch(source, callback, options));
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} in Phase 8.
    protected final <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, BiConsumer<@Nullable T, T> callback, WatchOptions options) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, options);
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    protected final <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, WatchCallback<T> callback) {
        return postWatch(source, callback, WatchOptions.DEFAULT);
    }

    /// Lazily watches {@code source} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    protected final <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, WatchCallback<T> callback) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, WatchOptions.DEFAULT);
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    protected final <T extends @Nullable Object> Subscription postWatch(
            Supplier<T> source, WatchCallback<T> callback, WatchOptions options) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(callback, "callback");
        Objects.requireNonNull(options, "options");
        return PostCommitEffects.schedule(runtime(), mountScope(), mountGuard(),
                post -> post.watch(source, callback, options));
    }

    /// Watches {@code source} under {@code options} on this mount, invoking {@code callback} with a per-run scope in Phase 8.
    protected final <T extends @Nullable Object> Subscription postWatch(
            ReadableSignal<T> source, WatchCallback<T> callback, WatchOptions options) {
        return postWatch(Objects.requireNonNull(source, "source")::get, callback, options);
    }

    /// Framework-owned sources for a single retained viewport item. External signals
    /// cannot be passed to the reconciliation write guard through this capability.
    @NotNullByDefault
    public static final class RowBinding<T> {
        /// Mount that created this binding.
        private final EffectScope owner;
        /// Value visible to the builder.
        private final Signal<T> value;
        /// Current visual index.
        private final IntSignal index;

        /// Always creates fresh sources.
        private RowBinding(EffectScope owner, T initial, int position) {
            this.owner = owner;
            value = Signal.of(initial);
            index = Signal.ofInt(position);
        }

        /// Binds a freshly realized slot to a new layout generation, even for a reused widget instance.
        public Widget realize(Widget widget) {
            if (owner.isDisposed()) throw new IllegalStateException("Detached row");
            if (widget.isMounted()) widget.host().recycleSlot(owner, widget);
            widget.store(WidgetAnimationSupport.ROW_GENERATION, NEXT.incrementAndGet());
            return widget;
        }

        /// Current bound value.
        public ReadableSignal<T> value() { return value; }

        /// Current zero-based position.
        public ReadableIntSignal index() { return index; }
    }

    /// Creates private inputs for a newly realized slot.
    protected <T> RowBinding<T> bindRow(T value, int position) {
        if (!isViewportClipBoundary()) throw new IllegalStateException("Not a virtual viewport");
        return new RowBinding<>(mountScope(), value, position);
    }

    /// Refreshes only bindings created by this viewport's current mount.
    protected <T> void updateRow(RowBinding<T> binding, T value, int position) {
        if (binding.owner != mountScope()) throw new IllegalStateException("Foreign row binding");
        var owner = host();
        owner.checkBinding(this);
        owner.update(binding.value, value, binding.index, position);
    }

    /// Releases generated child descriptions on unmount.
    void detach() {
        onUnmount();
    }

    /// Hook invoked immediately before {@link TreeReconciler} disposes this node's physical children.
    void beforeDisposeChildren() {}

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

    /// Optional exact extent, subject to parent limits.
    private static final PropertyKey<Size> FIXED = new PropertyKey<>();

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

    /// Returns the opt-in raster cache policy for this widget.
    public final RasterCachePolicy rasterCachePolicy() {
        return WidgetPaintHintSupport.rasterCachePolicy(this);
    }

    /// Configures the opt-in raster cache hint for this widget's subtree.
    public final Widget rasterCachePolicy(RasterCachePolicy policy) {
        checkMutation();
        Objects.requireNonNull(policy, "policy");
        var previous = rasterCachePolicy();
        if (previous != policy) {
            setProperty(WidgetPaintHintSupport.RASTER_CACHE, policy == RasterCachePolicy.NONE ? null : policy);
            markHitGeometryDirty();
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Enables or disables static subtree raster caching for this widget.
    public final Widget cacheStaticRaster(boolean enabled) {
        return rasterCachePolicy(enabled
                ? RasterCachePolicy.STATIC_SUBTREE
                : RasterCachePolicy.NONE);
    }

    /// Reports whether this widget is a plain-text layout leaf (allows fast text-only layout heuristics).
    public boolean isTextOnlyLayoutLeaf() {
        return false;
    }

    /// Resolves effective corner radii at {@code scale}; defaults to {@link StyleKey#CORNER_RADII}.
    public org.glavo.oruto.base.geometry.CornerRadii resolvedCornerRadii(float scale) {
        return presented(StyleKey.CORNER_RADII);
    }

    /// Optional stateless painter drawing this widget's primary content directly into its base display list.
    /// Returning a value-equal {@code record} enables display-list reuse without extra overlay wrapper layers.
    public @Nullable Consumer<org.glavo.oruto.scene.Canvas> recordPrimaryPaint(Rect localArea, float scale, boolean ePaper) {
        return null;
    }

    /// Whether this subtree paints above ordinary siblings within ancestor clips.
    public boolean isOverlay() {
        return false;
    }

    /// Whether system Back should first dispatch Escape for this overlay.
    /// Overlays participating directly in a nested Back stack can opt out.
    public boolean isEscapeOnBackEnabled() {
        return true;
    }

    /// Relative stacking priority among non-modal overlays within the same stacking scope.
    /// Higher values paint and hit-test above lower values; modal barriers always rank highest.
    public int overlayPriority() {
        return 0;
    }

    /// Receives a press outside an open overlay before normal pointer dispatch.
    public void onOutsidePress() {}

    /// Most recent parent constraints, or null before layout and after unmount.
    public final @Nullable BoxConstraints lastLayoutConstraints() {
        return isMounted() ? runtime().layoutEngine().lastConstraints(this) : null;
    }

    /// Inspects cached styles without evaluating bindings or creating a resolver.
    public final @Unmodifiable List<StyleInspection> inspectStyles() {
        return WidgetStyleSupport.inspectStyles(this);
    }

    /// Inspects part declarations without creating resolvers or evaluating bindings.
    public final @Unmodifiable Map<PartId, @Unmodifiable List<StyleInspection>> inspectPartStyles() {
        return WidgetStyleSupport.inspectPartStyles(this);
    }

    /// Computes the full on-demand style cascade priority trace for this widget without storing per-frame state.
    public final @Unmodifiable List<StylePropertyTrace> inspectStyleCascade() {
        return WidgetStyleSupport.inspectStyleCascade(this);
    }

    /// Computes on-demand style cascade priority traces for each declared control part.
    public final @Unmodifiable Map<PartId, @Unmodifiable List<StylePropertyTrace>> inspectPartStyleCascades() {
        return WidgetStyleSupport.inspectPartStyleCascades(this);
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
        return !isMounted() || subtreePaintDirty;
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

    /// Horizontal document offset for input causality in locally positioned viewports.
    public double viewportOffsetX() { return 0; }

    /// Vertical document offset for input causality in locally positioned viewports.
    public double viewportOffsetY() { return 0; }

    /// Whether direct children have a local paint and hit order independent of document order.
    public boolean hasLocalPaintPriority() { return false; }

    /// Nonnegative layer within this container, below global overlays and modal barriers.
    public int localPaintPriority(Widget child) { return 0; }

    /// Ordinary widgets share the enclosing coordinate space.
    @Override
    public boolean isViewportClipBoundary() {
        return false;
    }

    /// Providers and rounded containers override the environment inherited by immediate descendants.
    protected Environment childEnvironment() {
        return environment;
    }

    /// Re-propagates {@link #childEnvironment()} to mounted descendants when derived context values change.
    protected final void refreshChildEnvironment() {
        if (isMounted()) host().refreshEnvironment(this);
    }

    /// Listens at the target or as an ancestor during bubbling.
    public final Widget onNavigation(Consumer<RoutedEventContext<UINavigationEvent>> listener) {
        onNavigation(EventPhase.AT_TARGET, listener);
        return onNavigation(EventPhase.BUBBLING, listener);
    }

    /// Installs a semantic handler for one routing phase.
    public final Widget onNavigation(EventPhase phase, Consumer<RoutedEventContext<UINavigationEvent>> listener) {
        return WidgetInputSupport.listen(this, WidgetInputSupport.NAVIGATION, phase, listener);
    }

    /// Delivers the current navigation phase.
    public final void deliverNavigation(RoutedEventContext<UINavigationEvent> context) {
        WidgetInputSupport.deliver(this, WidgetInputSupport.NAVIGATION, context);
    }

    /// Listens for raw gamepad button events at target or during bubbling.
    public final Widget onGamepadButton(Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        onGamepadButton(EventPhase.AT_TARGET, listener);
        return onGamepadButton(EventPhase.BUBBLING, listener);
    }

    /// Installs a raw gamepad button handler for one routing phase.
    public final Widget onGamepadButton(EventPhase phase, Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        return WidgetInputSupport.listen(this, WidgetInputSupport.GAMEPAD_BUTTON, phase, listener);
    }

    /// Delivers the current raw gamepad button phase.
    public final void deliverGamepadButton(RoutedEventContext<GamepadButtonEvent> context) {
        WidgetInputSupport.deliver(this, WidgetInputSupport.GAMEPAD_BUTTON, context);
    }

    /// Listens for raw gamepad axis events at target or during bubbling.
    public final Widget onGamepadAxis(Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        onGamepadAxis(EventPhase.AT_TARGET, listener);
        return onGamepadAxis(EventPhase.BUBBLING, listener);
    }

    /// Installs a raw gamepad axis handler for one routing phase.
    public final Widget onGamepadAxis(EventPhase phase, Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        return WidgetInputSupport.listen(this, WidgetInputSupport.GAMEPAD_AXIS, phase, listener);
    }

    /// Delivers the current raw gamepad axis phase.
    public final void deliverGamepadAxis(RoutedEventContext<GamepadAxisEvent> context) {
        WidgetInputSupport.deliver(this, WidgetInputSupport.GAMEPAD_AXIS, context);
    }

    /// Focus service of this mount.
    public final FocusManager focusManager() { return runtime().focusManager(); }

    /// Replaces explicit spatial links.
    public final Widget focusNeighbors(FocusNeighbors neighbors) { return setProperty(WidgetFocusSupport.NEIGHBORS, neighbors); }

    /// Returns explicit spatial links when present.
    public final @Nullable FocusNeighbors focusNeighbors() { return property(WidgetFocusSupport.NEIGHBORS); }

    /// Returns this widget's focus attachment.
    public final @Nullable FocusHandle focusHandle() { return property(WidgetFocusSupport.HANDLE); }

    /// Attaches a {@link FocusEditable} delegate for composite controls wrapping a final focusable child.
    public final Widget focusEditable(@Nullable FocusEditable editable) {
        return setProperty(WidgetFocusSupport.FOCUS_EDITABLE, editable);
    }

    /// Resolves this widget's direct or delegated {@link FocusEditable}, or {@code null}.
    public final @Nullable FocusEditable resolvedFocusEditable() {
        if (this instanceof FocusEditable editable) return editable;
        return property(WidgetFocusSupport.FOCUS_EDITABLE);
    }

    /// Transfers exclusive ownership of the handle.
    public final Widget focusHandle(@Nullable FocusHandle handle) {
        return WidgetFocusSupport.focusHandle(this, handle);
    }

    /// Delivers one direct or bubbling notification.
    public final void deliverFocus(FocusEvent event) {
        WidgetFocusSupport.deliverFocus(this, event);
    }

    /// Observes FOCUS events.
    public final Widget onFocus(Consumer<FocusEvent> listener) {
        return WidgetFocusSupport.listenFocus(this, FocusEventKind.FOCUS, listener);
    }

    /// Observes BLUR events.
    public final Widget onBlur(Consumer<FocusEvent> listener) {
        return WidgetFocusSupport.listenFocus(this, FocusEventKind.BLUR, listener);
    }

    /// Observes FOCUS_IN events.
    public final Widget onFocusIn(Consumer<FocusEvent> listener) {
        return WidgetFocusSupport.listenFocus(this, FocusEventKind.FOCUS_IN, listener);
    }

    /// Observes FOCUS_OUT events.
    public final Widget onFocusOut(Consumer<FocusEvent> listener) {
        return WidgetFocusSupport.listenFocus(this, FocusEventKind.FOCUS_OUT, listener);
    }

    /// Installs or clears an in-app drag source handler using default pointer thresholds.
    public final Widget dragSource(@Nullable DragSourceHandler handler) {
        return dragSource(handler, -1f, DragActivation.DRAG);
    }

    /// Installs a drag source with the default movement threshold for each pointer kind.
    public final Widget dragSource(@Nullable DragSourceHandler handler, DragActivation activation) {
        return dragSource(handler, -1f, activation);
    }

    /// Installs or clears an in-app drag source handler with an explicit activation threshold in dp.
    /// Negative thresholds select the platform defaults (5 dp mouse/pen, 8 dp touch).
    public final Widget dragSource(@Nullable DragSourceHandler handler, float thresholdDp) {
        return dragSource(handler, thresholdDp, DragActivation.DRAG);
    }

    /// Sets the activation distance or long-press tolerance. Negative values use pointer defaults.
    public final Widget dragSource(@Nullable DragSourceHandler handler, float thresholdDp, DragActivation activation) {
        return WidgetDragDropSupport.dragSource(this, handler, thresholdDp, activation);
    }

    /// Drag initiation policy, defaulting to movement.
    public final DragActivation dragActivation() {
        return WidgetDragDropSupport.dragActivation(this);
    }

    /// Returns the attached drag source handler, or {@code null} if absent.
    public final @Nullable DragSourceHandler dragSource() {
        return property(WidgetDragDropSupport.DRAG_SOURCE);
    }

    /// Returns the explicit drag activation threshold in dp, or {@code -1f} when using defaults.
    public final float dragThresholdDp() {
        return WidgetDragDropSupport.dragThresholdDp(this);
    }

    /// Installs or clears an in-app drop target handler.
    public final Widget dropTarget(@Nullable WidgetDropHandler handler) {
        return setProperty(WidgetDragDropSupport.DROP_TARGET, handler);
    }

    /// Returns the attached drop target handler, or {@code null} if absent.
    public final @Nullable WidgetDropHandler dropTarget() {
        return property(WidgetDragDropSupport.DROP_TARGET);
    }

    /// Allows inline targets to refine the default cursor.
    protected CursorShape pointerCursor(CursorShape fallback) { return fallback; }
}
