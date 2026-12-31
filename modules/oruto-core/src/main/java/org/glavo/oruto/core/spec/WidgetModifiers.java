package org.glavo.oruto.core.spec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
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
import org.glavo.oruto.base.geometry.Insets;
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
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable modifier bag shared by all declarative {@link AbstractWidgetSpec} instances.
///
/// Unmodified nodes share {@link #EMPTY} so plain widget descriptions carry zero extra allocations.
@NotNullByDefault
public final class WidgetModifiers {
    /// Shared singleton representing no modifiers.
    public static final WidgetModifiers EMPTY = new WidgetModifiers(
            null, null, null, null, false, false, null, null, null, Map.of(),
            null, false, List.of(), false, null, null, null, null,
            List.of(), List.of(), List.of(), List.of(), null, null, null, null, null, null,
            null, null, List.of()
    );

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

    /// Single immutable pointer listener entry.
    @NotNullByDefault
    public record PointerEntry(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        /// Validates non-null phase and listener.
        public PointerEntry {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(listener, "listener");
        }
    }

    /// Single immutable keyboard listener entry.
    @NotNullByDefault
    public record KeyEntry(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        /// Validates non-null phase and listener.
        public KeyEntry {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(listener, "listener");
        }
    }

    /// Single immutable raw gamepad button listener entry.
    @NotNullByDefault
    public record GamepadButtonEntry(EventPhase phase, Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        /// Validates non-null phase and listener.
        public GamepadButtonEntry {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(listener, "listener");
        }
    }

    /// Single immutable raw gamepad axis listener entry.
    @NotNullByDefault
    public record GamepadAxisEntry(EventPhase phase, Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        /// Validates non-null phase and listener.
        public GamepadAxisEntry {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(listener, "listener");
        }
    }

    /// Optional style sheet applied before mount.
    private final @Nullable StyleSheet styleSheet;
    /// Optional disabled state slot.
    private final @Nullable BooleanProp disabled;
    /// Optional opacity style slot.
    private final @Nullable FloatProp opacity;
    /// Optional accessible name slot.
    private final @Nullable Prop<@Nullable String> semanticName;
    /// Marks the node as sensitive for privacy handling.
    private final boolean sensitive;
    /// Opts the node out of inherited redaction reasons.
    private final boolean unredacted;
    /// Optional automation tag.
    private final @Nullable String tag;
    /// Optional focus handle attachment.
    private final @Nullable FocusHandle focusHandle;
    /// Optional focus scope policy.
    private final @Nullable FocusScopeConfig focusScope;
    /// Optional focused value entries.
    private final @Unmodifiable Map<FocusedValueKey<?>, Object> focusedValues;
    /// Optional access-key mnemonic sequence.
    private final @Nullable String accessKey;
    /// Marks this node as an access-key scope boundary.
    private final boolean accessKeyScope;
    /// Optional keyboard accelerator bindings.
    private final @Unmodifiable List<AcceleratorEntry> accelerators;
    /// Whether to cache the static subtree raster.
    private final boolean cacheStaticRaster;
    /// Optional enter presence transition.
    private final @Nullable PresenceTransition enterTransition;
    /// Optional exit presence transition.
    private final @Nullable PresenceTransition exitTransition;
    /// Optional shared element specification.
    private final @Nullable SharedElementSpec sharedElement;
    /// Optional layout animation specification.
    private final @Nullable LayoutAnimationSpec layoutAnimation;
    /// Optional pointer event listeners.
    private final @Unmodifiable List<PointerEntry> pointerListeners;
    /// Optional key event listeners.
    private final @Unmodifiable List<KeyEntry> keyListeners;
    /// Optional raw gamepad button listeners.
    private final @Unmodifiable List<GamepadButtonEntry> gamepadButtonListeners;
    /// Optional raw gamepad axis listeners.
    private final @Unmodifiable List<GamepadAxisEntry> gamepadAxisListeners;
    /// Optional bring-into-view handler.
    private final @Nullable Consumer<BringIntoViewEvent> onBringIntoView;
    /// Optional effective-viewport listener.
    private final @Nullable Consumer<EffectiveViewport> onEffectiveViewportChanged;
    /// Optional shortcut-override negotiation handler.
    private final @Nullable Consumer<ShortcutOverrideEvent> onShortcutOverride;
    /// Optional pre-mount fixed size override.
    private final @Nullable org.glavo.oruto.base.geometry.Size fixedSize;
    /// Optional non-rectangular hit mask evaluated in local bounds coordinates.
    private final @Nullable HitShape hitShape;
    /// Optional device-agnostic outward logical hit expansion.
    private final @Nullable Insets hitInsets;
    /// Optional static or reactive widget-level animation toggle.
    private final @Nullable BooleanProp animationsEnabled;
    /// Optional ambient transaction policy override.
    private final @Nullable TransactionPolicy transactionPolicy;
    /// Optional foreground activation callbacks executed with each active scope.
    private final @Unmodifiable List<Consumer<EffectScope>> whenActiveListeners;

    /// Full immutable constructor.
    private WidgetModifiers(
            @Nullable StyleSheet styleSheet,
            @Nullable BooleanProp disabled,
            @Nullable FloatProp opacity,
            @Nullable Prop<@Nullable String> semanticName,
            boolean sensitive,
            boolean unredacted,
            @Nullable String tag,
            @Nullable FocusHandle focusHandle,
            @Nullable FocusScopeConfig focusScope,
            @Unmodifiable Map<FocusedValueKey<?>, Object> focusedValues,
            @Nullable String accessKey,
            boolean accessKeyScope,
            @Unmodifiable List<AcceleratorEntry> accelerators,
            boolean cacheStaticRaster,
            @Nullable PresenceTransition enterTransition,
            @Nullable PresenceTransition exitTransition,
            @Nullable SharedElementSpec sharedElement,
            @Nullable LayoutAnimationSpec layoutAnimation,
            @Unmodifiable List<PointerEntry> pointerListeners,
            @Unmodifiable List<KeyEntry> keyListeners,
            @Unmodifiable List<GamepadButtonEntry> gamepadButtonListeners,
            @Unmodifiable List<GamepadAxisEntry> gamepadAxisListeners,
            @Nullable Consumer<BringIntoViewEvent> onBringIntoView,
            @Nullable Consumer<EffectiveViewport> onEffectiveViewportChanged,
            @Nullable Consumer<ShortcutOverrideEvent> onShortcutOverride,
            @Nullable org.glavo.oruto.base.geometry.Size fixedSize,
            @Nullable HitShape hitShape,
            @Nullable Insets hitInsets,
            @Nullable BooleanProp animationsEnabled,
            @Nullable TransactionPolicy transactionPolicy,
            @Unmodifiable List<Consumer<EffectScope>> whenActiveListeners
    ) {
        this.styleSheet = styleSheet;
        this.disabled = disabled;
        this.opacity = opacity;
        this.semanticName = semanticName;
        this.sensitive = sensitive;
        this.unredacted = unredacted;
        this.tag = tag;
        this.focusHandle = focusHandle;
        this.focusScope = focusScope;
        this.focusedValues = focusedValues;
        this.accessKey = accessKey;
        this.accessKeyScope = accessKeyScope;
        this.accelerators = accelerators;
        this.cacheStaticRaster = cacheStaticRaster;
        this.enterTransition = enterTransition;
        this.exitTransition = exitTransition;
        this.sharedElement = sharedElement;
        this.layoutAnimation = layoutAnimation;
        this.pointerListeners = pointerListeners;
        this.keyListeners = keyListeners;
        this.gamepadButtonListeners = gamepadButtonListeners;
        this.gamepadAxisListeners = gamepadAxisListeners;
        this.onBringIntoView = onBringIntoView;
        this.onEffectiveViewportChanged = onEffectiveViewportChanged;
        this.onShortcutOverride = onShortcutOverride;
        this.fixedSize = fixedSize;
        this.hitShape = hitShape;
        this.hitInsets = hitInsets;
        this.animationsEnabled = animationsEnabled;
        this.transactionPolicy = transactionPolicy;
        this.whenActiveListeners = whenActiveListeners;
    }

    /// Returns a copy replacing only the specified fields via a shared factory helper.
    private WidgetModifiers copy(
            @Nullable StyleSheet styleSheet,
            @Nullable BooleanProp disabled,
            @Nullable FloatProp opacity,
            @Nullable Prop<@Nullable String> semanticName,
            boolean sensitive,
            boolean unredacted,
            @Nullable String tag,
            @Nullable FocusHandle focusHandle,
            @Nullable FocusScopeConfig focusScope,
            @Unmodifiable Map<FocusedValueKey<?>, Object> focusedValues,
            @Nullable String accessKey,
            boolean accessKeyScope,
            @Unmodifiable List<AcceleratorEntry> accelerators,
            boolean cacheStaticRaster,
            @Nullable PresenceTransition enterTransition,
            @Nullable PresenceTransition exitTransition,
            @Nullable SharedElementSpec sharedElement,
            @Nullable LayoutAnimationSpec layoutAnimation,
            @Unmodifiable List<PointerEntry> pointerListeners,
            @Unmodifiable List<KeyEntry> keyListeners,
            @Nullable Consumer<BringIntoViewEvent> onBringIntoView,
            @Nullable Consumer<EffectiveViewport> onEffectiveViewportChanged,
            @Nullable Consumer<ShortcutOverrideEvent> onShortcutOverride,
            @Nullable org.glavo.oruto.base.geometry.Size fixedSize
    ) {
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, gamepadButtonListeners, gamepadAxisListeners,
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, hitShape, hitInsets,
                animationsEnabled, transactionPolicy, whenActiveListeners);
    }

    /// Returns a copy with {@code styleSheet}.
    public WidgetModifiers withStyle(StyleSheet styleSheet) {
        Objects.requireNonNull(styleSheet, "styleSheet");
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code disabled}.
    public WidgetModifiers withDisabled(BooleanProp disabled) {
        Objects.requireNonNull(disabled, "disabled");
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code opacity}.
    public WidgetModifiers withOpacity(FloatProp opacity) {
        Objects.requireNonNull(opacity, "opacity");
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code semanticName}.
    public WidgetModifiers withSemanticName(Prop<@Nullable String> semanticName) {
        Objects.requireNonNull(semanticName, "semanticName");
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code sensitive}.
    public WidgetModifiers withSensitive(boolean sensitive) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code unredacted}.
    public WidgetModifiers withUnredacted(boolean unredacted) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with automation {@code tag}.
    public WidgetModifiers withTag(String tag) {
        Objects.requireNonNull(tag, "tag");
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code focusHandle}.
    public WidgetModifiers withFocusHandle(@Nullable FocusHandle focusHandle) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code focusScope}, preserving any previously assigned navigation group
    /// when {@code focusScope} does not specify one.
    public WidgetModifiers withFocusScope(FocusScopeConfig focusScope) {
        Objects.requireNonNull(focusScope, "focusScope");
        FocusScopeConfig merged = focusScope.navigationGroup() == null
                && this.focusScope != null && this.focusScope.navigationGroup() != null
                ? focusScope.withNavigationGroup(this.focusScope.navigationGroup())
                : focusScope;
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, merged, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy assigning or clearing a declarative {@link NavigationGroupId} on {@code focusScope}.
    public WidgetModifiers withNavigationGroup(@Nullable NavigationGroupId group) {
        FocusScopeConfig base = focusScope == null ? FocusScopeConfig.DEFAULT : focusScope;
        FocusScopeConfig next = base.withNavigationGroup(group);
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, next, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy adding a {@link FocusedValueKey} binding.
    public <T> WidgetModifiers withFocusedValue(FocusedValueKey<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        var next = new LinkedHashMap<FocusedValueKey<?>, Object>(focusedValues);
        next.put(key, value);
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, Map.copyOf(next), accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code accessKey}.
    public WidgetModifiers withAccessKey(@Nullable String accessKey) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code accessKeyScope}.
    public WidgetModifiers withAccessKeyScope(boolean accessKeyScope) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy appending an accelerator binding.
    public WidgetModifiers withAccelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                                           Runnable action) {
        return withAccelerator(accelerator, enabled, action, null);
    }

    /// Returns a copy appending an accelerator binding with an optional prefix-hint description.
    public WidgetModifiers withAccelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                                           Runnable action, @Nullable String description) {
        var next = new ArrayList<>(accelerators);
        next.add(new AcceleratorEntry(Objects.requireNonNull(accelerator, "accelerator"), null, enabled, action, description));
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, List.copyOf(next),
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy appending a platform-resolved {@link StandardShortcut} binding.
    public WidgetModifiers withStandardShortcut(StandardShortcut shortcut, @Nullable BooleanSupplier enabled,
                                                Runnable action, @Nullable String description) {
        var next = new ArrayList<>(accelerators);
        next.add(new AcceleratorEntry(null, Objects.requireNonNull(shortcut, "shortcut"), enabled, action, description));
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, List.copyOf(next),
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code cacheStaticRaster}.
    public WidgetModifiers withCacheStaticRaster(boolean cacheStaticRaster) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code enterTransition}.
    public WidgetModifiers withEnterTransition(@Nullable PresenceTransition enterTransition) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code exitTransition}.
    public WidgetModifiers withExitTransition(@Nullable PresenceTransition exitTransition) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code sharedElement}.
    public WidgetModifiers withSharedElement(@Nullable SharedElementSpec sharedElement) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code layoutAnimation}.
    public WidgetModifiers withLayoutAnimation(@Nullable LayoutAnimationSpec layoutAnimation) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy appending a pointer event listener.
    public WidgetModifiers withPointerListener(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        var next = new ArrayList<>(pointerListeners);
        next.add(new PointerEntry(phase, listener));
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                List.copyOf(next), keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy appending a key event listener.
    public WidgetModifiers withKeyListener(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        var next = new ArrayList<>(keyListeners);
        next.add(new KeyEntry(phase, listener));
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, List.copyOf(next), onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy appending a raw gamepad button listener.
    public WidgetModifiers withGamepadButtonListener(EventPhase phase,
                                                     Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        var next = new ArrayList<>(gamepadButtonListeners);
        next.add(new GamepadButtonEntry(phase, listener));
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, List.copyOf(next), gamepadAxisListeners,
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, hitShape, hitInsets,
                animationsEnabled, transactionPolicy, whenActiveListeners);
    }

    /// Returns a copy appending a raw gamepad axis listener.
    public WidgetModifiers withGamepadAxisListener(EventPhase phase,
                                                   Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        var next = new ArrayList<>(gamepadAxisListeners);
        next.add(new GamepadAxisEntry(phase, listener));
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, gamepadButtonListeners, List.copyOf(next),
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, hitShape, hitInsets,
                animationsEnabled, transactionPolicy, whenActiveListeners);
    }

    /// Returns a copy with {@code onBringIntoView}.
    public WidgetModifiers withOnBringIntoView(@Nullable Consumer<BringIntoViewEvent> handler) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, handler, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code onEffectiveViewportChanged}.
    public WidgetModifiers withOnEffectiveViewportChanged(@Nullable Consumer<EffectiveViewport> listener) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, listener,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with {@code onShortcutOverride}.
    public WidgetModifiers withOnShortcutOverride(@Nullable Consumer<ShortcutOverrideEvent> handler) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                handler, fixedSize);
    }

    /// Returns a copy with exact pre-mount {@code fixedSize}.
    public WidgetModifiers withFixedSize(@Nullable org.glavo.oruto.base.geometry.Size fixedSize) {
        return copy(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, onBringIntoView, onEffectiveViewportChanged,
                onShortcutOverride, fixedSize);
    }

    /// Returns a copy with non-rectangular local {@code hitShape}.
    public WidgetModifiers withHitShape(@Nullable HitShape shape) {
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, gamepadButtonListeners, gamepadAxisListeners,
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, shape, hitInsets,
                animationsEnabled, transactionPolicy, whenActiveListeners);
    }

    /// Returns a copy with device-agnostic outward logical {@code hitInsets}.
    public WidgetModifiers withHitInsets(@Nullable Insets expansion) {
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, gamepadButtonListeners, gamepadAxisListeners,
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, hitShape, expansion,
                animationsEnabled, transactionPolicy, whenActiveListeners);
    }

    /// Returns a copy with widget-level {@code animationsEnabled} override.
    public WidgetModifiers withAnimationsEnabled(@Nullable BooleanProp animationsEnabled) {
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, gamepadButtonListeners, gamepadAxisListeners,
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, hitShape, hitInsets,
                animationsEnabled, transactionPolicy, whenActiveListeners);
    }

    /// Returns a copy with ambient {@code transactionPolicy}.
    public WidgetModifiers withTransactionPolicy(@Nullable TransactionPolicy transactionPolicy) {
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, gamepadButtonListeners, gamepadAxisListeners,
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, hitShape, hitInsets,
                animationsEnabled, transactionPolicy, whenActiveListeners);
    }

    /// Returns a copy appending a foreground activation listener.
    public WidgetModifiers withWhenActive(Consumer<EffectScope> setup) {
        Objects.requireNonNull(setup, "setup");
        var next = new ArrayList<>(whenActiveListeners);
        next.add(setup);
        return new WidgetModifiers(styleSheet, disabled, opacity, semanticName, sensitive, unredacted,
                tag, focusHandle, focusScope, focusedValues, accessKey, accessKeyScope, accelerators,
                cacheStaticRaster, enterTransition, exitTransition, sharedElement, layoutAnimation,
                pointerListeners, keyListeners, gamepadButtonListeners, gamepadAxisListeners,
                onBringIntoView, onEffectiveViewportChanged, onShortcutOverride, fixedSize, hitShape, hitInsets,
                animationsEnabled, transactionPolicy, List.copyOf(next));
    }

    /// Applies all configured modifiers to a freshly materialized {@code target} widget.
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void applyTo(Widget target) {
        if (this == EMPTY) return;
        if (styleSheet != null) target.style(styleSheet);
        if (fixedSize != null) target.fixedSize(fixedSize.width(), fixedSize.height());
        if (disabled != null) disabled.apply(target, target::disabled);
        if (opacity != null) {
            opacity.apply(target, value -> target.style(b -> b.set(StyleKey.OPACITY, value)));
        }
        if (semanticName != null) {
            semanticName.apply(target, name -> {
                if (name != null) target.semanticName(name);
            });
        }
        if (sensitive) target.sensitive(true);
        if (unredacted) target.unredacted(true);
        if (tag != null) target.testTag(tag);
        if (focusHandle != null) target.focusHandle(focusHandle);
        if (focusScope != null) target.focusScope(focusScope);
        for (var entry : focusedValues.entrySet()) {
            target.focusedValue((FocusedValueKey) entry.getKey(), entry.getValue());
        }
        if (accessKey != null) target.accessKey(accessKey);
        if (accessKeyScope) target.accessKeyScope(true);
        for (var acc : accelerators) {
            if (acc.standardShortcut() != null) {
                target.standardShortcut(acc.standardShortcut(), acc.enabled(), acc.action(), acc.description());
            } else {
                target.accelerator(Objects.requireNonNull(acc.accelerator()), acc.enabled(), acc.action(), acc.description());
            }
        }
        if (cacheStaticRaster) target.cacheStaticRaster(true);
        if (enterTransition != null || exitTransition != null) {
            target.transition(enterTransition, exitTransition);
        }
        if (sharedElement != null) target.sharedElement(sharedElement);
        if (layoutAnimation != null) target.animateLayout(layoutAnimation);
        for (var p : pointerListeners) target.onPointer(p.phase(), p.listener());
        for (var k : keyListeners) target.onKey(k.phase(), k.listener());
        for (var b : gamepadButtonListeners) target.onGamepadButton(b.phase(), b.listener());
        for (var a : gamepadAxisListeners) target.onGamepadAxis(a.phase(), a.listener());
        if (onBringIntoView != null) target.onBringIntoView(onBringIntoView);
        if (onEffectiveViewportChanged != null) target.onEffectiveViewportChanged(onEffectiveViewportChanged);
        if (onShortcutOverride != null) target.onShortcutOverride(onShortcutOverride);
        if (hitShape != null) target.hitShape(hitShape);
        if (hitInsets != null) target.hitInsets(hitInsets);
        if (transactionPolicy != null) target.transactionPolicy(transactionPolicy);
        if (animationsEnabled != null) animationsEnabled.apply(target, target::animationsEnabled);
        for (int i = 0; i < whenActiveListeners.size(); i++) {
            target.whenActive(whenActiveListeners.get(i));
        }
    }
}
