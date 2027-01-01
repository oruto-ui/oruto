package org.glavo.oruto.core.spec;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.animation.LayoutAnimationSpec;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SharedElementSpec;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.focus.FocusHandle;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.focus.FocusedValueKey;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.GamepadAxisEvent;
import org.glavo.oruto.core.input.GamepadButtonEvent;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticActionHandler;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleSheet;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Base class for immutable {@link WidgetSpec} descriptions sharing the standard modifier API.
@NotNullByDefault
public abstract class AbstractWidgetSpec<S extends AbstractWidgetSpec<S>> implements WidgetSpec {
    /// Immutable modifier bag shared across unconfigured nodes via {@link WidgetModifiers#EMPTY}.
    protected final WidgetModifiers modifiers;

    /// Stores the immutable modifier bag.
    protected AbstractWidgetSpec(WidgetModifiers modifiers) {
        this.modifiers = modifiers;
    }

    /// Returns a new spec copy carrying {@code next} modifiers.
    protected abstract S withModifiers(WidgetModifiers next);

    /// Constructs the concrete retained {@link Widget} instance before modifiers are applied.
    protected abstract Widget createWidget();

    /// Materializes a fresh {@link Widget} and applies all accumulated modifiers.
    @Override
    public final Widget materialize() {
        Widget widget = createWidget();
        modifiers.applyTo(widget);
        return widget;
    }

    /// Applies an immutable {@link StyleSheet}.
    public final S style(StyleSheet sheet) {
        return withModifiers(modifiers.withStyle(sheet));
    }

    /// Applies a fixed logical size override.
    public final S fixedSize(float width, float height) {
        return withModifiers(modifiers.withFixedSize(new Size(width, height)));
    }

    /// Applies a static disabled flag.
    public final S disabled(boolean value) {
        return withModifiers(modifiers.withDisabled(BooleanProp.of(value)));
    }

    /// Binds a reactive disabled signal.
    public final S disabled(ReadableBooleanSignal signal) {
        return withModifiers(modifiers.withDisabled(BooleanProp.bind(signal)));
    }

    /// Applies a static opacity.
    public final S opacity(float value) {
        return withModifiers(modifiers.withOpacity(FloatProp.of(value)));
    }

    /// Binds a reactive opacity signal.
    public final S opacity(ReadableFloatSignal signal) {
        return withModifiers(modifiers.withOpacity(FloatProp.bind(signal)));
    }

    /// Applies a static accessible name.
    public final S semanticName(String name) {
        return withModifiers(modifiers.withSemanticName(Prop.of(name)));
    }

    /// Binds a reactive accessible name signal.
    public final S semanticName(ReadableSignal<@Nullable String> signal) {
        return withModifiers(modifiers.withSemanticName(Prop.bind(signal)));
    }

    /// Overrides the semantic role without subclassing.
    public final S semanticRole(@Nullable SemanticRole role) {
        return withModifiers(modifiers.withSemanticRole(role));
    }

    /// Sets or clears the secondary accessible description.
    public final S semanticDescription(@Nullable String description) {
        return withModifiers(modifiers.withSemanticDescription(description));
    }

    /// Merges non-boundary descendant semantics into this node.
    public final S mergeSemantics() {
        return withModifiers(modifiers.withSemanticMergePolicy(SemanticMergePolicy.MERGE_DESCENDANTS));
    }

    /// Clears descendant semantics and exposes only this node's explicit properties and actions.
    public final S clearAndSetSemantics() {
        return withModifiers(modifiers.withSemanticMergePolicy(SemanticMergePolicy.CLEAR_AND_SET));
    }

    /// Clears descendant semantics and replaces this node's accessible name.
    public final S clearAndSetSemantics(String name) {
        return withModifiers(modifiers.withSemanticName(Prop.of(name))
                .withSemanticMergePolicy(SemanticMergePolicy.CLEAR_AND_SET));
    }

    /// Hides or reveals this subtree in the merged accessibility tree.
    public final S semanticInvisible(boolean hidden) {
        return withModifiers(modifiers.withSemanticInvisible(hidden));
    }

    /// Registers a widget-level handler for a standard semantic action.
    public final S onSemanticAction(SemanticAction action, SemanticActionHandler handler) {
        return withModifiers(modifiers.withSemanticAction(action, handler));
    }

    /// Registers a parameterless widget-level semantic action handler returning {@code true}.
    public final S onSemanticAction(SemanticAction action, Runnable handler) {
        return withModifiers(modifiers.withSemanticAction(action, (_, _) -> {
            handler.run();
            return true;
        }));
    }

    /// Registers an always-enabled custom semantic action.
    public final S customSemanticAction(String id, String label, Runnable action) {
        return withModifiers(modifiers.withCustomSemanticAction(id, label, null, action));
    }

    /// Registers a custom semantic action with an optional enabled predicate.
    public final S customSemanticAction(String id, String label,
                                        @Nullable BooleanSupplier enabled, Runnable action) {
        return withModifiers(modifiers.withCustomSemanticAction(id, label, enabled, action));
    }

    /// Marks the widget as sensitive for privacy handling.
    public final S sensitive(boolean value) {
        return withModifiers(modifiers.withSensitive(value));
    }

    /// Opts the widget out of inherited redaction reasons.
    public final S unredacted(boolean value) {
        return withModifiers(modifiers.withUnredacted(value));
    }

    /// Sets an automation tag independent of accessible name.
    public final S testTag(String value) {
        return withModifiers(modifiers.withTag(value));
    }

    /// Attaches an optional {@link FocusHandle}.
    public final S focusHandle(@Nullable FocusHandle handle) {
        return withModifiers(modifiers.withFocusHandle(handle));
    }

    /// Configures a local {@link FocusScopeConfig}.
    public final S focusScope(FocusScopeConfig config) {
        return withModifiers(modifiers.withFocusScope(config));
    }

    /// Assigns or clears a declarative {@link NavigationGroupId} for multi-device or dual-stick routing.
    public final S navigationGroup(@Nullable NavigationGroupId group) {
        return withModifiers(modifiers.withNavigationGroup(group));
    }

    /// Exposes a contextual value along the focus ancestor chain.
    public final <T> S focusedValue(FocusedValueKey<T> key, T value) {
        return withModifiers(modifiers.withFocusedValue(key, value));
    }

    /// Configures an access-key mnemonic sequence.
    public final S accessKey(@Nullable String sequence) {
        return withModifiers(modifiers.withAccessKey(sequence));
    }

    /// Marks this widget as a nested access-key scope boundary.
    public final S accessKeyScope(boolean enabled) {
        return withModifiers(modifiers.withAccessKeyScope(enabled));
    }

    /// Attaches a keyboard accelerator binding.
    public final S accelerator(KeyboardAccelerator accelerator, Runnable action) {
        return withModifiers(modifiers.withAccelerator(accelerator, null, action));
    }

    /// Attaches a conditionally enabled keyboard accelerator binding.
    public final S accelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled, Runnable action) {
        return withModifiers(modifiers.withAccelerator(accelerator, enabled, action));
    }

    /// Attaches a conditionally enabled keyboard accelerator binding with a prefix-hint description.
    public final S accelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                               Runnable action, @Nullable String description) {
        return withModifiers(modifiers.withAccelerator(accelerator, enabled, action, description));
    }

    /// Attaches a platform-resolved {@link StandardShortcut} binding.
    public final S standardShortcut(StandardShortcut shortcut, Runnable action) {
        return standardShortcut(shortcut, null, action, null);
    }

    /// Attaches a conditionally enabled platform-resolved {@link StandardShortcut} binding.
    public final S standardShortcut(StandardShortcut shortcut, @Nullable BooleanSupplier enabled, Runnable action) {
        return standardShortcut(shortcut, enabled, action, null);
    }

    /// Attaches a platform-resolved shortcut with an optional prefix-hint description.
    public final S standardShortcut(StandardShortcut shortcut, @Nullable BooleanSupplier enabled,
                                    Runnable action, @Nullable String description) {
        return withModifiers(modifiers.withStandardShortcut(shortcut, enabled, action, description));
    }

    /// Enables or disables static subtree raster caching.
    public final S cacheStaticRaster(boolean enabled) {
        return withModifiers(modifiers.withCacheStaticRaster(enabled));
    }

    /// Sets both enter and exit presence transitions.
    public final S transition(@Nullable PresenceTransition enter, @Nullable PresenceTransition exit) {
        return withModifiers(modifiers.withEnterTransition(enter).withExitTransition(exit));
    }

    /// Sets the enter presence transition.
    public final S enterTransition(@Nullable PresenceTransition transition) {
        return withModifiers(modifiers.withEnterTransition(transition));
    }

    /// Sets the exit presence transition.
    public final S exitTransition(@Nullable PresenceTransition transition) {
        return withModifiers(modifiers.withExitTransition(transition));
    }

    /// Sets a shared element transition specification.
    public final S sharedElement(@Nullable SharedElementSpec spec) {
        return withModifiers(modifiers.withSharedElement(spec));
    }

    /// Sets a layout animation specification.
    public final S animateLayout(@Nullable LayoutAnimationSpec spec) {
        return withModifiers(modifiers.withLayoutAnimation(spec));
    }

    /// Registers a pointer event listener for {@code phase}.
    public final S onPointer(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        return withModifiers(modifiers.withPointerListener(phase, listener));
    }

    /// Registers a key event listener for {@code phase}.
    public final S onKey(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        return withModifiers(modifiers.withKeyListener(phase, listener));
    }

    /// Registers a read-only post-route pointer observer invoked even when propagation was stopped.
    public final S onPointerObserved(Consumer<RoutedEventContext<PointerEvent>> listener) {
        return withModifiers(modifiers.withPointerObserver(listener));
    }

    /// Registers a read-only post-route key observer invoked even when propagation was stopped.
    public final S onKeyObserved(Consumer<RoutedEventContext<KeyEvent>> listener) {
        return withModifiers(modifiers.withKeyObserver(listener));
    }

    /// Registers a read-only post-route navigation observer invoked even when propagation was stopped.
    public final S onNavigationObserved(Consumer<RoutedEventContext<UINavigationEvent>> listener) {
        return withModifiers(modifiers.withNavigationObserver(listener));
    }

    /// Sets the normalized transform origin `(0..1, 0..1)` for visual scale and rotation.
    public final S transformOrigin(float normalizedX, float normalizedY) {
        return transformOrigin(new Point(normalizedX, normalizedY));
    }

    /// Sets the normalized transform origin for visual scale and rotation.
    public final S transformOrigin(@Nullable Point origin) {
        return withModifiers(modifiers.withTransformOrigin(origin));
    }

    /// Registers a raw gamepad button listener for target and bubbling phases.
    public final S onGamepadButton(Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        return withModifiers(modifiers.withGamepadButtonListener(EventPhase.AT_TARGET, listener)
                .withGamepadButtonListener(EventPhase.BUBBLING, listener));
    }

    /// Registers a raw gamepad button listener for {@code phase}.
    public final S onGamepadButton(EventPhase phase, Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        return withModifiers(modifiers.withGamepadButtonListener(phase, listener));
    }

    /// Registers a raw gamepad axis listener for target and bubbling phases.
    public final S onGamepadAxis(Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        return withModifiers(modifiers.withGamepadAxisListener(EventPhase.AT_TARGET, listener)
                .withGamepadAxisListener(EventPhase.BUBBLING, listener));
    }

    /// Registers a raw gamepad axis listener for {@code phase}.
    public final S onGamepadAxis(EventPhase phase, Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        return withModifiers(modifiers.withGamepadAxisListener(phase, listener));
    }

    /// Registers a bubbling bring-into-view handler.
    public final S onBringIntoView(@Nullable Consumer<BringIntoViewEvent> handler) {
        return withModifiers(modifiers.withOnBringIntoView(handler));
    }

    /// Installs or clears a four-phase {@link NestedScrollConnection} on the materialized widget.
    public final S nestedScroll(@Nullable NestedScrollConnection connection) {
        return withModifiers(modifiers.withNestedScroll(connection));
    }

    /// Registers an effective-viewport visibility observer.
    public final S onEffectiveViewportChanged(@Nullable Consumer<EffectiveViewport> listener) {
        return withModifiers(modifiers.withOnEffectiveViewportChanged(listener));
    }

    /// Registers a shortcut-override negotiation handler.
    public final S onShortcutOverride(@Nullable Consumer<ShortcutOverrideEvent> handler) {
        return withModifiers(modifiers.withOnShortcutOverride(handler));
    }

    /// Sets a non-rectangular local {@link HitShape} mask.
    public final S hitShape(@Nullable HitShape shape) {
        return withModifiers(modifiers.withHitShape(shape));
    }

    /// Sets device-agnostic outward logical {@link Insets} hit expansion.
    public final S hitInsets(@Nullable Insets expansion) {
        return withModifiers(modifiers.withHitInsets(expansion));
    }

    /// Sets uniform device-agnostic outward logical hit expansion on all four edges.
    public final S hitInsets(float all) {
        return withModifiers(modifiers.withHitInsets(Insets.all(all)));
    }

    /// Statically enables or disables animations on this widget and inheriting descendants.
    public final S animationsEnabled(boolean value) {
        return withModifiers(modifiers.withAnimationsEnabled(BooleanProp.of(value)));
    }

    /// Reactively enables or disables animations on this widget and inheriting descendants.
    public final S animationsEnabled(ReadableBooleanSignal signal) {
        return withModifiers(modifiers.withAnimationsEnabled(BooleanProp.bind(signal)));
    }

    /// Configures the ambient {@link TransactionPolicy} for this widget subtree.
    public final S transactionPolicy(TransactionPolicy policy) {
        return withModifiers(modifiers.withTransactionPolicy(policy));
    }

    /// Registers a foreground side-effect callback executed against each active scope lifetime.
    public final S whenActive(Consumer<EffectScope> setup) {
        return withModifiers(modifiers.withWhenActive(setup));
    }

    /// Attaches a reusable zero-wrapper {@link WidgetDirective} to the materialized widget.
    public final S use(WidgetDirective directive) {
        return withModifiers(modifiers.withDirective(directive));
    }
}
