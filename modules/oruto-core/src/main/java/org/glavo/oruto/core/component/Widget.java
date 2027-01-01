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
import org.glavo.oruto.core.internal.CompositionAttachment;
import org.glavo.oruto.scene.RasterCachePolicy;
import org.glavo.oruto.scene.composition.CompositionTrack;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.scene.composition.ScrollExpression;
import org.glavo.oruto.scene.composition.ScrollOpacityTrack;
import org.glavo.oruto.scene.composition.ScrollTransformTrack;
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
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.AccessKeyManager;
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
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.BringIntoViewParticipant;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.spec.WidgetDirective;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleInspection;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.StyleSheet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;
import org.jetbrains.annotations.Unmodifiable;

/// Thin retained node. A mount owns its effects, while extension slots are paid for on demand.
@NotNullByDefault
public abstract non-sealed class Widget implements WidgetSource, LayoutParticipant {
    /// Sparse direct and bubbling callbacks.
    private static final PropertyKey<EnumMap<FocusEventKind, Consumer<FocusEvent>>> FOCUS_EVENTS = new PropertyKey<>();
    /// Optional reactive attachment.
    private static final PropertyKey<FocusHandle> HANDLE = new PropertyKey<>();
    /// Optional spatial overrides.
    private static final PropertyKey<FocusNeighbors> NEIGHBORS = new PropertyKey<>();
    /// Optional delegated {@link FocusEditable} handler for wrapped focusable controls.
    private static final PropertyKey<FocusEditable> FOCUS_EDITABLE = new PropertyKey<>();

    /// Optional semantic handlers share the sparse event store.
    private static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<UINavigationEvent>>>> NAVIGATION = new PropertyKey<>();
    /// Optional raw gamepad button listeners.
    private static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<GamepadButtonEvent>>>> GAMEPAD_BUTTON = new PropertyKey<>();
    /// Optional raw gamepad axis listeners.
    private static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<GamepadAxisEvent>>>> GAMEPAD_AXIS = new PropertyKey<>();

    /// Optional policy registration.
    private static final PropertyKey<HitTestPolicy> POLICY = new PropertyKey<>();
    /// Optional slop registration.
    private static final PropertyKey<Boolean> SLOP = new PropertyKey<>();
    /// Optional non-rectangular hit mask evaluated in local bounds coordinates.
    private static final PropertyKey<HitShape> HIT_SHAPE = new PropertyKey<>();
    /// Optional device-agnostic outward logical hit expansion.
    private static final PropertyKey<Insets> HIT_INSETS = new PropertyKey<>();
    /// Optional focusable registration.
    private static final PropertyKey<Boolean> FOCUSABLE = new PropertyKey<>();
    /// Optional focus scope registration.
    private static final PropertyKey<FocusScopeConfig> FOCUS_SCOPE = new PropertyKey<>();
    /// Optional tag registration.
    private static final PropertyKey<String> TAG = new PropertyKey<>();
    /// Optional name registration.
    private static final PropertyKey<String> NAME = new PropertyKey<>();
    /// Optional sensitive registration.
    private static final PropertyKey<Boolean> SENSITIVE = new PropertyKey<>();
    /// Optional opt-out from inherited redaction reasons.
    private static final PropertyKey<Boolean> UNREDACTED = new PropertyKey<>();
    /// Optional focus-chain contextual values keyed by identity.
    private static final PropertyKey<Map<FocusedValueKey<?>, Object>> FOCUSED_VALUES = new PropertyKey<>();
    /// Optional bubbling bring-into-view handler.
    private static final PropertyKey<Consumer<BringIntoViewEvent>> BRING_INTO_VIEW = new PropertyKey<>();
    /// Optional effective-viewport visibility listener.
    private static final PropertyKey<Consumer<EffectiveViewport>> EFFECTIVE_VIEWPORT_LISTENER = new PropertyKey<>();
    /// Optional lazily created signal for effective-viewport visibility.
    private static final PropertyKey<Signal<EffectiveViewport>> EFFECTIVE_VIEWPORT_SIGNAL = new PropertyKey<>();
    /// Optional keyboard accelerator bindings owned by this widget.
    private static final PropertyKey<List<AcceleratorBinding>> ACCELERATORS = new PropertyKey<>();
    /// Optional platform-resolved standard shortcut bindings owned by this widget.
    private static final PropertyKey<List<StandardShortcutBinding>> STANDARD_SHORTCUTS = new PropertyKey<>();
    /// Optional normalized access-key mnemonic sequence.
    private static final PropertyKey<String> ACCESS_KEY = new PropertyKey<>();
    /// Marks this widget as a nested access-key scope boundary.
    private static final PropertyKey<Boolean> ACCESS_KEY_SCOPE = new PropertyKey<>();
    /// Optional custom handler invoked when this widget's access key matches.
    private static final PropertyKey<Runnable> ON_ACCESS_KEY = new PropertyKey<>();
    /// Optional shortcut-override negotiation handler consulted before window-scoped accelerators fire.
    private static final PropertyKey<Consumer<ShortcutOverrideEvent>> SHORTCUT_OVERRIDE = new PropertyKey<>();
    /// Optional pre-mount dynamic property effect binders attached on every mount.
    private static final PropertyKey<List<Consumer<EffectScope>>> MOUNT_EFFECTS = new PropertyKey<>();
    /// Optional foreground activation callbacks invoked for each active scope lifetime.
    private static final PropertyKey<List<Consumer<EffectScope>>> ACTIVE_HOOKS = new PropertyKey<>();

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
    /// Optional pointer registration.
    private static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<PointerEvent>>>> POINTER = new PropertyKey<>();
    /// Optional keyboard registration.
    private static final PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<KeyEvent>>>> KEYBOARD = new PropertyKey<>();
    /// Independent of user business keys.
    private static final AtomicLong NEXT = new AtomicLong();
    /// Optional in-app drag source handler.
    private static final PropertyKey<DragSourceHandler> DRAG_SOURCE = new PropertyKey<>();
    /// Optional custom drag activation distance in logical units.
    private static final PropertyKey<Float> DRAG_THRESHOLD = new PropertyKey<>();
    /// Non-default drag initiation policy.
    private static final PropertyKey<DragActivation> DRAG_ACTIVATION = new PropertyKey<>();
    /// Optional in-app drop target handler.
    private static final PropertyKey<WidgetDropHandler> DROP_TARGET = new PropertyKey<>();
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

    /// Resolves application overrides, scroll-driven expressions, and skin motion for projection.
    public final @Nullable CompositionBinding projectedComposition(Rect bounds, long nowNanos) {
        return WidgetAnimationSupport.projectedComposition(this, bounds, nowNanos);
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

    /// Stable identity of the mounted widget's style opacity.
    public final long styleOpacitySlot() { return WidgetStyleSupport.styleSlot(this, WidgetStyleSupport.STYLE_OPACITY); }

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
        return setProperty(POLICY, Objects.requireNonNull(policy));
    }

    /// Containers are transparent to input until a target registration is present.
    public final HitTestPolicy hitTestPolicy() {
        @Nullable HitTestPolicy policy = property(POLICY);
        if (policy != null) return policy;
        return hasGestureRecognizers() || property(POINTER) != null || property(DRAG_SOURCE) != null
                || property(DROP_TARGET) != null || isFocusable() ? HitTestPolicy.OPAQUE : HitTestPolicy.PASSTHROUGH;
    }

    /// Enables a minimum 44 dp target for direct touch.
    public final Widget touchSlopEnabled(boolean enabled) {
        return setProperty(SLOP, enabled ? Boolean.TRUE : null);
    }

    /// Whether the widget itself accepts expanded touch hits.
    public final boolean touchSlopEnabled() {
        return Boolean.TRUE.equals(property(SLOP));
    }

    /// Sets an immutable non-rectangular hit mask evaluated in local bounds coordinates.
    public final Widget hitShape(@Nullable HitShape shape) {
        return setProperty(HIT_SHAPE, shape);
    }

    /// Returns the optional local {@link HitShape}, or {@code null} for rectangular bounds.
    public final @Nullable HitShape hitShape() {
        return property(HIT_SHAPE);
    }

    /// Sets device-agnostic outward logical hit expansion (null or zero clears expansion).
    public final Widget hitInsets(@Nullable Insets expansion) {
        return setProperty(HIT_INSETS, expansion == null || expansion.isZero() ? null : expansion);
    }

    /// Sets uniform device-agnostic outward logical hit expansion on all four edges.
    public final Widget hitInsets(float all) {
        return hitInsets(Insets.all(all));
    }

    /// Returns the optional outward logical {@link Insets}, or {@code null}.
    public final @Nullable Insets hitInsets() {
        return property(HIT_INSETS);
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
        return setProperty(FOCUSABLE, enabled ? Boolean.TRUE : null);
    }

    /// Whether this widget itself can receive focus.
    public final boolean isFocusable() {
        return Boolean.TRUE.equals(property(FOCUSABLE));
    }

    /// Configures sequential traversal and optional focus containment.
    public final Widget focusScope(FocusScopeConfig config) {
        return setProperty(FOCUS_SCOPE, Objects.requireNonNull(config));
    }

    /// Local navigation policy.
    public final FocusScopeConfig focusScope() {
        return Objects.requireNonNullElse(property(FOCUS_SCOPE), FocusScopeConfig.DEFAULT);
    }

    /// Assigns or clears the declarative device-navigation group on this widget's {@link FocusScopeConfig}.
    public final Widget navigationGroup(@Nullable NavigationGroupId group) {
        return focusScope(focusScope().withNavigationGroup(group));
    }

    /// Returns the local navigation group assigned directly to this widget, or {@code null}.
    public final @Nullable NavigationGroupId navigationGroup() {
        return focusScope().navigationGroup();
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
        checkMutation();
        Objects.requireNonNull(key, "key");
        @Nullable Map<FocusedValueKey<?>, Object> map = property(FOCUSED_VALUES);
        if (value == null) {
            if (map == null || !map.containsKey(key)) return this;
            map.remove(key);
            if (map.isEmpty()) store(FOCUSED_VALUES, null);
        } else {
            if (map == null) {
                map = new IdentityHashMap<>();
                store(FOCUSED_VALUES, map);
            }
            if (Objects.equals(map.get(key), value)) return this;
            map.put(key, value);
        }
        if (isMounted() && runtime().focusManager().isAncestorOrSelfFocused(this)) {
            runtime().focusManager().refreshFocusedValues();
        }
        return this;
    }

    /// Reads a focused value attached directly to this widget without walking ancestors.
    @SuppressWarnings("unchecked")
    public final <T> @Nullable T localFocusedValue(FocusedValueKey<T> key) {
        Objects.requireNonNull(key, "key");
        @Nullable Map<FocusedValueKey<?>, Object> map = property(FOCUSED_VALUES);
        return map == null ? null : (T) map.get(key);
    }

    /// Returns a read-only view of this widget's local focused-value bindings.
    public final @UnmodifiableView Map<FocusedValueKey<?>, Object> localFocusedValuesMap() {
        @Nullable Map<FocusedValueKey<?>, Object> map = property(FOCUSED_VALUES);
        return map == null ? Map.of() : Collections.unmodifiableMap(map);
    }

    /// Installs or clears a handler invoked during bubbling {@link #bringIntoView} traversal.
    public final Widget onBringIntoView(@Nullable Consumer<BringIntoViewEvent> handler) {
        checkMutation();
        store(BRING_INTO_VIEW, handler);
        return this;
    }

    /// Bubbles a minimal animated reveal request from this widget up the tree.
    public final void bringIntoView() {
        bringIntoView(BringIntoViewOptions.MINIMAL);
    }

    /// Bubbles a reveal request with {@code options} from this widget up the tree.
    /// If layout geometry is not yet available, defers once until after the next commit.
    public final void bringIntoView(BringIntoViewOptions options) {
        Objects.requireNonNull(options, "options");
        dispatchBringIntoView(options, true);
    }

    /// Executes synchronous bubbling reveal traversal with optional one-shot deferral.
    private void dispatchBringIntoView(BringIntoViewOptions options, boolean allowDefer) {
        if (!isMounted()) throw new IllegalStateException("Detached widget");
        host().checkThread();
        @Nullable LayoutGeometry geo = layoutGeometry();
        if (geo == null) {
            // Allow hidden containers (e.g., collapsed Activity-backed Disclosure) to expand before layout.
            for (@Nullable Widget ancestor = parent; ancestor != null; ancestor = ancestor.parent) {
                @Nullable Consumer<BringIntoViewEvent> handler = ancestor.property(BRING_INTO_VIEW);
                if (handler != null) {
                    Rect fallback = options.targetRect() != null ? options.targetRect() : new Rect(0f, 0f, 0f, 0f);
                    var event = new BringIntoViewEvent(this, fallback, options);
                    handler.accept(event);
                    if (event.isHandled()) return;
                }
            }
            if (allowDefer) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) dispatchBringIntoView(options, false);
                });
            }
            return;
        }
        Rect initial = options.targetRect() != null
                ? options.targetRect()
                : new Rect(0f, 0f, geo.logicalBounds().width(), geo.logicalBounds().height());
        var event = new BringIntoViewEvent(this, initial, options);
        Widget child = this;
        for (@Nullable Widget ancestor = child.parent; ancestor != null; child = ancestor, ancestor = ancestor.parent) {
            Rect rect = event.targetRect();
            if (child.layoutGeometry() != null) {
                Rect cb = PaintOrder.bounds(child);
                rect = new Rect(rect.x() + cb.x(), rect.y() + cb.y(), rect.width(), rect.height());
            }
            if (ancestor instanceof ScrollableViewport vp) {
                rect = new Rect(
                        rect.x() - (float) vp.scrollTranslationX(),
                        rect.y() - (float) vp.scrollTranslationY(),
                        rect.width(), rect.height());
            }
            event.setTargetRect(rect);
            @Nullable Consumer<BringIntoViewEvent> handler = ancestor.property(BRING_INTO_VIEW);
            if (handler != null) {
                handler.accept(event);
                if (event.isHandled()) return;
            }
            if (ancestor instanceof BringIntoViewParticipant participant) {
                participant.handleBringIntoView(event);
                if (event.isHandled()) return;
            }
        }
    }

    /// Registers or clears an opt-in callback notified after commit when clipped visibility changes.
    public final Widget onEffectiveViewportChanged(@Nullable Consumer<EffectiveViewport> listener) {
        checkMutation();
        store(EFFECTIVE_VIEWPORT_LISTENER, listener);
        if (isMounted()) runtime().syncEffectiveViewportObserver(this);
        return this;
    }

    /// Returns a lazily created reactive signal tracking this widget's effective viewport.
    public final ReadableSignal<EffectiveViewport> effectiveViewportSignal() {
        @Nullable Signal<EffectiveViewport> signal = property(EFFECTIVE_VIEWPORT_SIGNAL);
        if (signal == null) {
            signal = Signal.of(EffectiveViewport.EMPTY);
            store(EFFECTIVE_VIEWPORT_SIGNAL, signal);
            if (isMounted()) runtime().syncEffectiveViewportObserver(this);
        }
        return signal;
    }

    /// Reports whether this widget has an active effective-viewport listener or signal.
    public final boolean hasEffectiveViewportObserver() {
        return property(EFFECTIVE_VIEWPORT_LISTENER) != null || property(EFFECTIVE_VIEWPORT_SIGNAL) != null;
    }

    /// Returns the attached effective-viewport listener, if any.
    public final @Nullable Consumer<EffectiveViewport> effectiveViewportListener() {
        return property(EFFECTIVE_VIEWPORT_LISTENER);
    }

    /// Returns the lazily created effective-viewport signal, if any.
    public final @Nullable Signal<EffectiveViewport> localEffectiveViewportSignal() {
        return property(EFFECTIVE_VIEWPORT_SIGNAL);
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
        checkMutation();
        Objects.requireNonNull(accelerator, "accelerator");
        Objects.requireNonNull(action, "action");
        @Nullable List<AcceleratorBinding> list = property(ACCELERATORS);
        if (list == null) {
            list = new ArrayList<>(2);
            store(ACCELERATORS, list);
        }
        list.add(new AcceleratorBinding(accelerator, action, enabled, description));
        if (isMounted()) runtime().syncAcceleratorOwner(this);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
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
        checkMutation();
        Objects.requireNonNull(shortcut, "shortcut");
        Objects.requireNonNull(action, "action");
        @Nullable List<StandardShortcutBinding> list = property(STANDARD_SHORTCUTS);
        if (list == null) {
            list = new ArrayList<>(2);
            store(STANDARD_SHORTCUTS, list);
        }
        list.add(new StandardShortcutBinding(shortcut, action, enabled, description));
        if (isMounted()) runtime().syncAcceleratorOwner(this);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Returns all {@link KeyboardAccelerator} declarations attached to this widget, resolving standard shortcuts
    /// against {@link Environment#SHORTCUT_PLATFORM}.
    public final @Unmodifiable List<KeyboardAccelerator> accelerators() {
        @Nullable List<AcceleratorBinding> list = property(ACCELERATORS);
        @Nullable List<StandardShortcutBinding> std = property(STANDARD_SHORTCUTS);
        if ((list == null || list.isEmpty()) && (std == null || std.isEmpty())) return List.of();
        var result = new ArrayList<KeyboardAccelerator>((list == null ? 0 : list.size()) + (std == null ? 0 : std.size()));
        if (list != null) {
            for (var binding : list) result.add(binding.accelerator());
        }
        if (std != null && !std.isEmpty()) {
            var platform = environment().get(Environment.SHORTCUT_PLATFORM);
            for (var binding : std) result.addAll(binding.shortcut().resolve(platform));
        }
        return List.copyOf(result);
    }

    /// Returns all active accelerator bindings including platform-resolved {@link StandardShortcut} entries.
    public final @Unmodifiable List<AcceleratorBinding> acceleratorBindings() {
        @Nullable List<AcceleratorBinding> list = property(ACCELERATORS);
        @Nullable List<StandardShortcutBinding> std = property(STANDARD_SHORTCUTS);
        if (std == null || std.isEmpty()) return list == null ? List.of() : List.copyOf(list);
        var platform = environment().get(Environment.SHORTCUT_PLATFORM);
        var combined = new ArrayList<AcceleratorBinding>((list == null ? 0 : list.size()) + std.size() * 2);
        if (list != null) combined.addAll(list);
        for (var binding : std) {
            for (var acc : binding.shortcut().resolve(platform)) {
                combined.add(new AcceleratorBinding(acc, binding.action(), binding.enabled(), binding.description()));
            }
        }
        return List.copyOf(combined);
    }

    /// Reports whether this widget owns any explicit or standard keyboard accelerator bindings.
    public final boolean hasAccelerators() {
        @Nullable List<AcceleratorBinding> list = property(ACCELERATORS);
        if (list != null && !list.isEmpty()) return true;
        @Nullable List<StandardShortcutBinding> std = property(STANDARD_SHORTCUTS);
        return std != null && !std.isEmpty();
    }

    /// Assigns or clears a `1..3` character ASCII access-key mnemonic for KeyTip discovery.
    public final Widget accessKey(@Nullable String sequence) {
        checkMutation();
        @Nullable String normalized = sequence == null ? null : AccessKeyManager.normalizeSequence(sequence);
        store(ACCESS_KEY, normalized);
        if (isMounted()) runtime().accessKeyManager().syncWidget(this);
        return this;
    }

    /// Returns the normalized access-key mnemonic, if any.
    public final @Nullable String accessKey() {
        return property(ACCESS_KEY);
    }

    /// Marks or unmarks this widget as a nested access-key scope boundary.
    public final Widget accessKeyScope(boolean isScope) {
        checkMutation();
        store(ACCESS_KEY_SCOPE, isScope ? Boolean.TRUE : null);
        return this;
    }

    /// Reports whether this widget defines a nested access-key scope.
    public final boolean isAccessKeyScope() {
        return Boolean.TRUE.equals(property(ACCESS_KEY_SCOPE));
    }

    /// Registers a handler allowing this widget to preempt window-scoped accelerators when it or a descendant has focus.
    public final Widget onShortcutOverride(@Nullable Consumer<ShortcutOverrideEvent> handler) {
        checkMutation();
        store(SHORTCUT_OVERRIDE, handler);
        return this;
    }

    /// Returns this widget's shortcut-override handler, if registered.
    public final @Nullable Consumer<ShortcutOverrideEvent> shortcutOverrideHandler() {
        return property(SHORTCUT_OVERRIDE);
    }

    /// Installs or clears the callback invoked when this widget's access key is triggered.
    public final Widget onAccessKeyInvoked(@Nullable Runnable handler) {
        checkMutation();
        store(ON_ACCESS_KEY, handler);
        return this;
    }

    /// Activates this widget via its access-key handler, falling back to keyboard focus when focusable.
    public void invokeAccessKey() {
        @Nullable Runnable handler = property(ON_ACCESS_KEY);
        if (handler != null) {
            handler.run();
        } else if (isMounted() && isFocusable()) {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.KEYBOARD);
        }
    }

    /// Appends a listener to a sparse per-phase chain.
    private <E> Widget listen(PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<E>>>> key,
                              EventPhase phase, Consumer<RoutedEventContext<E>> listener) {
        checkMutation();
        Objects.requireNonNull(phase);
        Objects.requireNonNull(listener);
        @Nullable EnumMap<EventPhase, Consumer<RoutedEventContext<E>>> handlers = property(key);
        if (handlers == null) {
            handlers = new EnumMap<>(EventPhase.class);
            store(key, handlers);
        }
        handlers.merge(phase, listener, Consumer::andThen);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Registrations in tie-breaking order, absent on widgets without gestures.
    private static final PropertyKey<ArrayList<GestureRecognizer>> RECOGNIZERS = new PropertyKey<>();

    /// Adds a recognizer by identity for subsequent presses.
    public final Widget addGestureRecognizer(GestureRecognizer recognizer) {
        checkMutation();
        Objects.requireNonNull(recognizer);
        @Nullable var recognizers = property(RECOGNIZERS);
        if (recognizers == null) {
            recognizers = new ArrayList<>();
            store(RECOGNIZERS, recognizers);
            invalidateGestureTarget();
        }
        for (var existing : recognizers) if (existing == recognizer) return this;
        recognizers.add(recognizer);
        return this;
    }

    /// Removes a registration by identity without cancelling already enrolled entries.
    public final Widget removeGestureRecognizer(GestureRecognizer recognizer) {
        checkMutation();
        Objects.requireNonNull(recognizer);
        @Nullable var recognizers = property(RECOGNIZERS);
        if (recognizers == null) return this;
        for (int i = 0; i < recognizers.size(); i++) {
            if (recognizers.get(i) != recognizer) continue;
            recognizers.remove(i);
            if (recognizers.isEmpty()) {
                store(RECOGNIZERS, null);
                invalidateGestureTarget();
            }
            break;
        }
        return this;
    }

    /// Refreshes the implicit hit policy after the first addition or last removal.
    private void invalidateGestureTarget() {
        if (isMounted()) {
            host().markHitGeometryDirty();
            markDirty(DirtyDomain.SEMANTICS);
        }
    }

    /// Snapshot of recognizers in registration order.
    public final @Unmodifiable List<GestureRecognizer> gestureRecognizers() {
        @Nullable var recognizers = property(RECOGNIZERS);
        return recognizers == null ? List.of() : List.copyOf(recognizers);
    }

    /// Whether this widget has any recognizers for future presses.
    public final boolean hasGestureRecognizers() {
        return property(RECOGNIZERS) != null;
    }

    /// Receives borrowed pointer cursors in registration order.
    public final Widget onPointer(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        boolean first = property(POINTER) == null;
        listen(POINTER, phase, listener);
        if (first && isMounted()) host().markHitGeometryDirty();
        return this;
    }

    /// Receives borrowed key cursors in registration order.
    public final Widget onKey(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        return listen(KEYBOARD, phase, listener);
    }

    /// Dispatches the current phase without creating iterators.
    private <E> void deliver(PropertyKey<EnumMap<EventPhase, Consumer<RoutedEventContext<E>>>> key,
                             RoutedEventContext<E> context) {
        if (context.currentTarget() != this) throw new IllegalArgumentException("Incorrect route target");
        @Nullable EnumMap<EventPhase, Consumer<RoutedEventContext<E>>> handlers = property(key);
        if (handlers != null) {
            @Nullable Consumer<RoutedEventContext<E>> handler = handlers.get(context.phase());
            if (handler != null) handler.accept(context);
        }
    }

    /// Delivers a live pointer cursor at this node.
    public final void deliverPointer(RoutedEventContext<PointerEvent> context) {
        deliver(POINTER, context);
    }

    /// Delivers a live key cursor at this node.
    public final void deliverKey(RoutedEventContext<KeyEvent> context) {
        deliver(KEYBOARD, context);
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
        var handle = focusHandle();
        if (handle != null) {
            store(HANDLE, null);
            handle.bind(null);
        }
        clearTransientInteraction();
    }

    /// Toggles one pseudo state and schedules resolution on a change.
    public final Widget setPseudoState(PseudoState state, boolean active) {
        checkMutation();
        if (updatePseudoState(state, active)) {
            markDirty(DirtyDomain.STYLE);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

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

    /// Enables reuse of this immutable scene fragment.
    public final Widget repaintBoundary(boolean enabled) {
        return setProperty(WidgetPaintHintSupport.REPAINT, enabled ? Boolean.TRUE : null);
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

    /// Whether scene projection can cache this subtree.
    public final boolean isRepaintBoundary() {
        return Boolean.TRUE.equals(property(WidgetPaintHintSupport.REPAINT));
    }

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
        return listen(NAVIGATION, phase, listener);
    }

    /// Delivers the current navigation phase.
    public final void deliverNavigation(RoutedEventContext<UINavigationEvent> context) {
        deliver(NAVIGATION, context);
    }

    /// Listens for raw gamepad button events at target or during bubbling.
    public final Widget onGamepadButton(Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        onGamepadButton(EventPhase.AT_TARGET, listener);
        return onGamepadButton(EventPhase.BUBBLING, listener);
    }

    /// Installs a raw gamepad button handler for one routing phase.
    public final Widget onGamepadButton(EventPhase phase, Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        return listen(GAMEPAD_BUTTON, phase, listener);
    }

    /// Delivers the current raw gamepad button phase.
    public final void deliverGamepadButton(RoutedEventContext<GamepadButtonEvent> context) {
        deliver(GAMEPAD_BUTTON, context);
    }

    /// Listens for raw gamepad axis events at target or during bubbling.
    public final Widget onGamepadAxis(Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        onGamepadAxis(EventPhase.AT_TARGET, listener);
        return onGamepadAxis(EventPhase.BUBBLING, listener);
    }

    /// Installs a raw gamepad axis handler for one routing phase.
    public final Widget onGamepadAxis(EventPhase phase, Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        return listen(GAMEPAD_AXIS, phase, listener);
    }

    /// Delivers the current raw gamepad axis phase.
    public final void deliverGamepadAxis(RoutedEventContext<GamepadAxisEvent> context) {
        deliver(GAMEPAD_AXIS, context);
    }

    /// Focus service of this mount.
    public final FocusManager focusManager() { return runtime().focusManager(); }

    /// Replaces explicit spatial links.
    public final Widget focusNeighbors(FocusNeighbors neighbors) { return setProperty(NEIGHBORS, neighbors); }

    /// Returns explicit spatial links when present.
    public final @Nullable FocusNeighbors focusNeighbors() { return property(NEIGHBORS); }

    /// Returns this widget's focus attachment.
    public final @Nullable FocusHandle focusHandle() { return property(HANDLE); }

    /// Attaches a {@link FocusEditable} delegate for composite controls wrapping a final focusable child.
    public final Widget focusEditable(@Nullable FocusEditable editable) {
        return setProperty(FOCUS_EDITABLE, editable);
    }

    /// Resolves this widget's direct or delegated {@link FocusEditable}, or {@code null}.
    public final @Nullable FocusEditable resolvedFocusEditable() {
        if (this instanceof FocusEditable editable) return editable;
        return property(FOCUS_EDITABLE);
    }

    /// Transfers exclusive ownership of the handle.
    public final Widget focusHandle(@Nullable FocusHandle handle) {
        checkMutation();
        var old = focusHandle();
        if (old == handle) return this;
        if (handle != null && handle.owner() != null) handle.owner().focusHandle(null);
        store(HANDLE, handle);
        if (old != null) old.bind(null);
        if (handle != null) handle.bind(this);
        return this;
    }

    /// Appends a callback in registration order.
    private Widget listenFocus(FocusEventKind kind, Consumer<FocusEvent> listener) {
        checkMutation();
        var events = property(FOCUS_EVENTS);
        if (events == null) {
            events = new EnumMap<>(FocusEventKind.class);
            store(FOCUS_EVENTS, events);
        }
        events.merge(kind, listener, Consumer::andThen);
        return this;
    }

    /// Delivers one direct or bubbling notification.
    public final void deliverFocus(FocusEvent event) {
        var events = property(FOCUS_EVENTS);
        if (events == null) return;
        var callback = events.get(event.kind());
        if (callback != null) callback.accept(event);
    }

    /// Observes FOCUS events.
    public final Widget onFocus(Consumer<FocusEvent> listener) {
        return listenFocus(FocusEventKind.FOCUS, listener);
    }

    /// Observes BLUR events.
    public final Widget onBlur(Consumer<FocusEvent> listener) {
        return listenFocus(FocusEventKind.BLUR, listener);
    }

    /// Observes FOCUS_IN events.
    public final Widget onFocusIn(Consumer<FocusEvent> listener) {
        return listenFocus(FocusEventKind.FOCUS_IN, listener);
    }

    /// Observes FOCUS_OUT events.
    public final Widget onFocusOut(Consumer<FocusEvent> listener) {
        return listenFocus(FocusEventKind.FOCUS_OUT, listener);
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
        checkMutation();
        Objects.requireNonNull(activation);
        if (handler != null && Float.isNaN(thresholdDp)) {
            throw new IllegalArgumentException("Drag threshold must not be NaN");
        }
        setProperty(DRAG_SOURCE, handler);
        store(DRAG_ACTIVATION, handler == null || activation == DragActivation.DRAG ? null : activation);
        store(DRAG_THRESHOLD, handler == null || thresholdDp < 0f ? null : thresholdDp);
        return this;
    }

    /// Drag initiation policy, defaulting to movement.
    public final DragActivation dragActivation() {
        return Objects.requireNonNullElse(property(DRAG_ACTIVATION), DragActivation.DRAG);
    }

    /// Returns the attached drag source handler, or {@code null} if absent.
    public final @Nullable DragSourceHandler dragSource() {
        return property(DRAG_SOURCE);
    }

    /// Returns the explicit drag activation threshold in dp, or {@code -1f} when using defaults.
    public final float dragThresholdDp() {
        @Nullable Float value = property(DRAG_THRESHOLD);
        return value == null ? -1f : value;
    }

    /// Installs or clears an in-app drop target handler.
    public final Widget dropTarget(@Nullable WidgetDropHandler handler) {
        return setProperty(DROP_TARGET, handler);
    }

    /// Returns the attached drop target handler, or {@code null} if absent.
    public final @Nullable WidgetDropHandler dropTarget() {
        return property(DROP_TARGET);
    }

    /// Allows inline targets to refine the default cursor.
    protected CursorShape pointerCursor(CursorShape fallback) { return fallback; }
}
