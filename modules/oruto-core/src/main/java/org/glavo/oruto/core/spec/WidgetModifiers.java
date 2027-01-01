package org.glavo.oruto.core.spec;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.animation.LayoutAnimationSpec;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SharedElementSpec;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.component.Widget;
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
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import org.glavo.oruto.core.input.StandardShortcut;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticActionHandler;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable modifier bag shared by all declarative {@link AbstractWidgetSpec} instances.
///
/// Stores only the three mergeable clusters ({@link StyleCluster}, {@link FocusScopeConfig},
/// and {@link TransitionCluster}) alongside compact {@link WidgetDirective} step arrays.
/// Unmodified nodes share {@link #EMPTY} with zero extra allocations.
@NotNullByDefault
public final class WidgetModifiers {
    /// Empty directive array sentinel.
    private static final WidgetDirective @Unmodifiable [] NO_DIRECTIVES = new WidgetDirective[0];

    /// Shared singleton representing no modifiers.
    public static final WidgetModifiers EMPTY = new WidgetModifiers(null, null, null, NO_DIRECTIVES, NO_DIRECTIVES);

    /// Single immutable keyboard accelerator or standard-shortcut binding entry.
    @NotNullByDefault
    public record AcceleratorEntry(
            @Nullable KeyboardAccelerator accelerator,
            @Nullable StandardShortcut standardShortcut,
            @Nullable BooleanSupplier enabled,
            Runnable action,
            @Nullable String description) {
        /// Validates that exactly one shortcut source is specified alongside a non-null action.
        public AcceleratorEntry {
            if ((accelerator == null) == (standardShortcut == null)) {
                throw new IllegalArgumentException("Expected either accelerator or standardShortcut");
            }
            Objects.requireNonNull(action, "action");
        }

        /// Creates an explicit accelerator entry without a description.
        public AcceleratorEntry(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled, Runnable action) {
            this(Objects.requireNonNull(accelerator, "accelerator"), null, enabled, action, null);
        }
    }

    /// Mergeable style inputs consolidated into a single {@link Widget#style} call on materialize.
    @NotNullByDefault
    private record StyleCluster(
            @Nullable StyleSheet styleSheet,
            @Nullable FloatProp opacity,
            @Nullable Point transformOrigin) {
        /// Applies merged style inputs to {@code target}.
        void applyTo(Widget target) {
            var local = target.localStyle();
            if (local == StyleSheet.EMPTY && opacity == null && transformOrigin == null && styleSheet != null) {
                target.style(styleSheet);
                return;
            }
            target.style(b -> {
                b.include(local);
                if (styleSheet != null) b.include(styleSheet);
                if (opacity != null) opacity.bindStyle(b, StyleKey.OPACITY);
                if (transformOrigin != null) b.transformOrigin(transformOrigin);
            });
        }
    }

    /// Mergeable enter/exit transition pair applied together via {@link Widget#transition}.
    @NotNullByDefault
    private record TransitionCluster(@Nullable PresenceTransition enter, @Nullable PresenceTransition exit) {}

    /// Merged style cluster, or {@code null} when no style modifiers were attached.
    private final @Nullable StyleCluster style;
    /// Merged focus scope configuration, or {@code null} when unset.
    private final @Nullable FocusScopeConfig focusScope;
    /// Merged presence transition pair, or {@code null} when unset.
    private final @Nullable TransitionCluster transitions;
    /// Ordered non-merging modifier steps applied before {@link #directives}.
    private final WidgetDirective @Unmodifiable [] steps;
    /// User-supplied directives applied strictly last so they observe all standard modifiers.
    private final WidgetDirective @Unmodifiable [] directives;

    /// Constructs an immutable snapshot.
    private WidgetModifiers(
            @Nullable StyleCluster style,
            @Nullable FocusScopeConfig focusScope,
            @Nullable TransitionCluster transitions,
            WidgetDirective @Unmodifiable [] steps,
            WidgetDirective @Unmodifiable [] directives) {
        this.style = style;
        this.focusScope = focusScope;
        this.transitions = transitions;
        this.steps = steps;
        this.directives = directives;
    }

    /// Returns a copy with {@code step} appended to the non-merging modifier array.
    private WidgetModifiers addStep(WidgetDirective step) {
        return new WidgetModifiers(style, focusScope, transitions, append(steps, step), directives);
    }

    /// Appends one element to an immutable array copy without mutating {@code array}.
    private static WidgetDirective @Unmodifiable [] append(WidgetDirective @Unmodifiable [] array, WidgetDirective item) {
        int len = array.length;
        WidgetDirective[] next = len == 0 ? new WidgetDirective[1] : Arrays.copyOf(array, len + 1);
        next[len] = item;
        return next;
    }

    /// Returns a copy with {@code styleSheet}.
    public WidgetModifiers withStyle(StyleSheet styleSheet) {
        Objects.requireNonNull(styleSheet, "styleSheet");
        var next = style == null
                ? new StyleCluster(styleSheet, null, null)
                : new StyleCluster(styleSheet, style.opacity(), style.transformOrigin());
        return new WidgetModifiers(next, focusScope, transitions, steps, directives);
    }

    /// Returns a copy with {@code disabled}.
    public WidgetModifiers withDisabled(BooleanProp disabled) {
        Objects.requireNonNull(disabled, "disabled");
        return addStep(target -> disabled.apply(target, target::disabled));
    }

    /// Returns a copy with {@code opacity}.
    public WidgetModifiers withOpacity(FloatProp opacity) {
        Objects.requireNonNull(opacity, "opacity");
        var next = style == null
                ? new StyleCluster(null, opacity, null)
                : new StyleCluster(style.styleSheet(), opacity, style.transformOrigin());
        return new WidgetModifiers(next, focusScope, transitions, steps, directives);
    }

    /// Returns a copy with normalized {@code transformOrigin} for scale and rotation.
    public WidgetModifiers withTransformOrigin(@Nullable Point transformOrigin) {
        if (transformOrigin != null && (!Float.isFinite(transformOrigin.x()) || !Float.isFinite(transformOrigin.y()))) {
            throw new IllegalArgumentException("Non-finite transform origin");
        }
        var next = style == null
                ? (transformOrigin == null ? null : new StyleCluster(null, null, transformOrigin))
                : (style.styleSheet() == null && style.opacity() == null && transformOrigin == null
                        ? null
                        : new StyleCluster(style.styleSheet(), style.opacity(), transformOrigin));
        return new WidgetModifiers(next, focusScope, transitions, steps, directives);
    }

    /// Returns a copy with {@code semanticName}.
    public WidgetModifiers withSemanticName(Prop<@Nullable String> semanticName) {
        Objects.requireNonNull(semanticName, "semanticName");
        return addStep(target -> semanticName.apply(target, target::semanticName));
    }

    /// Returns a copy overriding the semantic role.
    public WidgetModifiers withSemanticRole(@Nullable SemanticRole role) {
        return addStep(target -> target.semanticRole(role));
    }

    /// Returns a copy setting the secondary accessible description.
    public WidgetModifiers withSemanticDescription(@Nullable String description) {
        return addStep(target -> target.semanticDescription(description));
    }

    /// Returns a copy configuring descendant semantic merging or clearing.
    public WidgetModifiers withSemanticMergePolicy(SemanticMergePolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return addStep(target -> target.semanticMergePolicy(policy));
    }

    /// Returns a copy toggling visibility in the merged accessibility tree.
    public WidgetModifiers withSemanticInvisible(boolean hidden) {
        return addStep(target -> target.semanticInvisible(hidden));
    }

    /// Returns a copy appending a widget-level semantic action handler.
    public WidgetModifiers withSemanticAction(SemanticAction action, SemanticActionHandler handler) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(handler, "handler");
        return addStep(target -> target.onSemanticAction(action, handler));
    }

    /// Returns a copy appending a custom semantic action entry.
    public WidgetModifiers withCustomSemanticAction(String id, String label,
                                                    @Nullable BooleanSupplier enabled, Runnable handler) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(handler, "handler");
        return addStep(target -> target.customSemanticAction(id, label, enabled, handler));
    }

    /// Returns a copy with {@code sensitive}.
    public WidgetModifiers withSensitive(boolean sensitive) {
        return addStep(target -> target.sensitive(sensitive));
    }

    /// Returns a copy with {@code unredacted}.
    public WidgetModifiers withUnredacted(boolean unredacted) {
        return addStep(target -> target.unredacted(unredacted));
    }

    /// Returns a copy with automation {@code tag}.
    public WidgetModifiers withTag(String tag) {
        Objects.requireNonNull(tag, "tag");
        return addStep(target -> target.testTag(tag));
    }

    /// Returns a copy with {@code focusHandle}.
    public WidgetModifiers withFocusHandle(@Nullable FocusHandle focusHandle) {
        return addStep(target -> target.focusHandle(focusHandle));
    }

    /// Returns a copy with {@code focusScope}, preserving any previously assigned navigation group
    /// when {@code focusScope} does not specify one.
    public WidgetModifiers withFocusScope(FocusScopeConfig focusScope) {
        Objects.requireNonNull(focusScope, "focusScope");
        var merged = focusScope.navigationGroup() == null
                && this.focusScope != null && this.focusScope.navigationGroup() != null
                ? focusScope.withNavigationGroup(this.focusScope.navigationGroup())
                : focusScope;
        return new WidgetModifiers(style, merged, transitions, steps, directives);
    }

    /// Returns a copy assigning or clearing a declarative {@link NavigationGroupId} on {@code focusScope}.
    public WidgetModifiers withNavigationGroup(@Nullable NavigationGroupId group) {
        FocusScopeConfig base = focusScope == null ? FocusScopeConfig.DEFAULT : focusScope;
        return new WidgetModifiers(style, base.withNavigationGroup(group), transitions, steps, directives);
    }

    /// Returns a copy adding a {@link FocusedValueKey} binding.
    public <T> WidgetModifiers withFocusedValue(FocusedValueKey<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        return addStep(target -> target.focusedValue(key, value));
    }

    /// Returns a copy with {@code accessKey}.
    public WidgetModifiers withAccessKey(@Nullable String accessKey) {
        return addStep(target -> target.accessKey(accessKey));
    }

    /// Returns a copy with {@code accessKeyScope}.
    public WidgetModifiers withAccessKeyScope(boolean accessKeyScope) {
        return addStep(target -> target.accessKeyScope(accessKeyScope));
    }

    /// Returns a copy appending an accelerator binding.
    public WidgetModifiers withAccelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                                           Runnable action) {
        return withAccelerator(accelerator, enabled, action, null);
    }

    /// Returns a copy appending an accelerator binding with an optional prefix-hint description.
    public WidgetModifiers withAccelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                                           Runnable action, @Nullable String description) {
        Objects.requireNonNull(accelerator, "accelerator");
        Objects.requireNonNull(action, "action");
        return addStep(target -> target.accelerator(accelerator, enabled, action, description));
    }

    /// Returns a copy appending a platform-resolved {@link StandardShortcut} binding.
    public WidgetModifiers withStandardShortcut(StandardShortcut shortcut, @Nullable BooleanSupplier enabled,
                                                Runnable action, @Nullable String description) {
        Objects.requireNonNull(shortcut, "shortcut");
        Objects.requireNonNull(action, "action");
        return addStep(target -> target.standardShortcut(shortcut, enabled, action, description));
    }

    /// Returns a copy with {@code cacheStaticRaster}.
    public WidgetModifiers withCacheStaticRaster(boolean cacheStaticRaster) {
        return addStep(target -> target.cacheStaticRaster(cacheStaticRaster));
    }

    /// Returns a copy with {@code enterTransition}.
    public WidgetModifiers withEnterTransition(@Nullable PresenceTransition enterTransition) {
        var next = transitions == null
                ? (enterTransition == null ? null : new TransitionCluster(enterTransition, null))
                : (enterTransition == null && transitions.exit() == null
                        ? null
                        : new TransitionCluster(enterTransition, transitions.exit()));
        return new WidgetModifiers(style, focusScope, next, steps, directives);
    }

    /// Returns a copy with {@code exitTransition}.
    public WidgetModifiers withExitTransition(@Nullable PresenceTransition exitTransition) {
        var next = transitions == null
                ? (exitTransition == null ? null : new TransitionCluster(null, exitTransition))
                : (transitions.enter() == null && exitTransition == null
                        ? null
                        : new TransitionCluster(transitions.enter(), exitTransition));
        return new WidgetModifiers(style, focusScope, next, steps, directives);
    }

    /// Returns a copy with {@code sharedElement}.
    public WidgetModifiers withSharedElement(@Nullable SharedElementSpec sharedElement) {
        return addStep(target -> target.sharedElement(sharedElement));
    }

    /// Returns a copy with {@code layoutAnimation}.
    public WidgetModifiers withLayoutAnimation(@Nullable LayoutAnimationSpec layoutAnimation) {
        return addStep(target -> target.animateLayout(layoutAnimation));
    }

    /// Returns a copy appending a pointer event listener.
    public WidgetModifiers withPointerListener(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(listener, "listener");
        return addStep(target -> target.onPointer(phase, listener));
    }

    /// Returns a copy appending a key event listener.
    public WidgetModifiers withKeyListener(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(listener, "listener");
        return addStep(target -> target.onKey(phase, listener));
    }

    /// Returns a copy appending a read-only post-route pointer observer.
    public WidgetModifiers withPointerObserver(Consumer<RoutedEventContext<PointerEvent>> listener) {
        Objects.requireNonNull(listener, "listener");
        return addStep(target -> target.onPointerObserved(listener));
    }

    /// Returns a copy appending a read-only post-route key observer.
    public WidgetModifiers withKeyObserver(Consumer<RoutedEventContext<KeyEvent>> listener) {
        Objects.requireNonNull(listener, "listener");
        return addStep(target -> target.onKeyObserved(listener));
    }

    /// Returns a copy appending a read-only post-route navigation observer.
    public WidgetModifiers withNavigationObserver(Consumer<RoutedEventContext<UINavigationEvent>> listener) {
        Objects.requireNonNull(listener, "listener");
        return addStep(target -> target.onNavigationObserved(listener));
    }

    /// Returns a copy appending a raw gamepad button listener.
    public WidgetModifiers withGamepadButtonListener(EventPhase phase,
                                                     Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(listener, "listener");
        return addStep(target -> target.onGamepadButton(phase, listener));
    }

    /// Returns a copy appending a raw gamepad axis listener.
    public WidgetModifiers withGamepadAxisListener(EventPhase phase,
                                                   Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(listener, "listener");
        return addStep(target -> target.onGamepadAxis(phase, listener));
    }

    /// Returns a copy with {@code onBringIntoView}.
    public WidgetModifiers withOnBringIntoView(@Nullable Consumer<BringIntoViewEvent> handler) {
        return addStep(target -> target.onBringIntoView(handler));
    }

    /// Returns a copy with {@code nestedScrollConnection}.
    public WidgetModifiers withNestedScroll(@Nullable NestedScrollConnection connection) {
        return addStep(target -> target.nestedScrollConnection(connection));
    }

    /// Returns a copy with {@code onEffectiveViewportChanged}.
    public WidgetModifiers withOnEffectiveViewportChanged(@Nullable Consumer<EffectiveViewport> listener) {
        return addStep(target -> target.onEffectiveViewportChanged(listener));
    }

    /// Returns a copy with {@code onShortcutOverride}.
    public WidgetModifiers withOnShortcutOverride(@Nullable Consumer<ShortcutOverrideEvent> handler) {
        return addStep(target -> target.onShortcutOverride(handler));
    }

    /// Returns a copy with exact pre-mount {@code fixedSize}.
    public WidgetModifiers withFixedSize(@Nullable Size fixedSize) {
        return addStep(target -> {
            if (fixedSize != null) target.fixedSize(fixedSize.width(), fixedSize.height());
        });
    }

    /// Returns a copy with non-rectangular local {@code hitShape}.
    public WidgetModifiers withHitShape(@Nullable HitShape shape) {
        return addStep(target -> target.hitShape(shape));
    }

    /// Returns a copy with device-agnostic outward logical {@code hitInsets}.
    public WidgetModifiers withHitInsets(@Nullable Insets expansion) {
        return addStep(target -> target.hitInsets(expansion));
    }

    /// Returns a copy with widget-level {@code animationsEnabled} override.
    public WidgetModifiers withAnimationsEnabled(@Nullable BooleanProp animationsEnabled) {
        return addStep(target -> {
            if (animationsEnabled != null) animationsEnabled.apply(target, target::animationsEnabled);
        });
    }

    /// Returns a copy with ambient {@code transactionPolicy}.
    public WidgetModifiers withTransactionPolicy(@Nullable TransactionPolicy transactionPolicy) {
        return addStep(target -> target.transactionPolicy(transactionPolicy));
    }

    /// Returns a copy appending a foreground activation listener.
    public WidgetModifiers withWhenActive(Consumer<EffectScope> setup) {
        Objects.requireNonNull(setup, "setup");
        return addStep(target -> target.whenActive(setup));
    }

    /// Returns a copy appending a zero-wrapper {@link WidgetDirective}; returns {@code this} for {@link WidgetDirective#EMPTY}.
    public WidgetModifiers withDirective(WidgetDirective directive) {
        Objects.requireNonNull(directive, "directive");
        if (directive == WidgetDirective.EMPTY) return this;
        return new WidgetModifiers(style, focusScope, transitions, steps, append(directives, directive));
    }

    /// Applies merged clusters, ordered modifier steps, and user directives to {@code target}.
    public void applyTo(Widget target) {
        if (this == EMPTY) return;
        if (style != null) style.applyTo(target);
        for (int i = 0; i < steps.length; i++) {
            steps[i].attach(target);
        }
        if (focusScope != null) target.focusScope(focusScope);
        if (transitions != null) target.transition(transitions.enter(), transitions.exit());
        // Apply directives last so they observe styles, tags, listeners, and focus handles.
        for (int i = 0; i < directives.length; i++) {
            directives[i].attach(target);
        }
    }
}
