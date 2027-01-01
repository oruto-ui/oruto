package org.glavo.oruto.core.spec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
/// Unmodified nodes share {@link #EMPTY} so plain widget descriptions carry zero extra allocations.
@NotNullByDefault
public final class WidgetModifiers {
    /// Shared singleton representing no modifiers.
    public static final WidgetModifiers EMPTY = new Builder().build();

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

    /// Listener registration shared by all routed event types.
    @NotNullByDefault
    private record EventEntry<E>(EventPhase phase, Consumer<RoutedEventContext<E>> listener) {
        /// Rejects incomplete registrations.
        EventEntry {
            validate(phase, listener);
        }

        /// Keeps validation consistent with the original public listener records.
        private static void validate(EventPhase phase, Consumer<?> listener) {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(listener, "listener");
        }
    }

    /// Single immutable pointer listener entry.
    @NotNullByDefault
    public record PointerEntry(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        /// Validates non-null phase and listener.
        public PointerEntry {
            EventEntry.validate(phase, listener);
        }
    }

    /// Single immutable keyboard listener entry.
    @NotNullByDefault
    public record KeyEntry(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        /// Validates non-null phase and listener.
        public KeyEntry {
            EventEntry.validate(phase, listener);
        }
    }

    /// Single immutable raw gamepad button listener entry.
    @NotNullByDefault
    public record GamepadButtonEntry(EventPhase phase, Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        /// Validates non-null phase and listener.
        public GamepadButtonEntry {
            EventEntry.validate(phase, listener);
        }
    }

    /// Single immutable raw gamepad axis listener entry.
    @NotNullByDefault
    public record GamepadAxisEntry(EventPhase phase, Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        /// Validates non-null phase and listener.
        public GamepadAxisEntry {
            EventEntry.validate(phase, listener);
        }
    }

    /// Single immutable widget-level standard semantic action entry.
    @NotNullByDefault
    private record SemanticActionEntry(SemanticAction action, SemanticActionHandler handler) {}

    /// Single immutable custom semantic action entry.
    @NotNullByDefault
    private record CustomActionModEntry(String id, String label, @Nullable BooleanSupplier enabled, Runnable handler) {}

    /// Mutable internal builder eliminating positional constructor repetition across {@code with*} methods.
    @NotNullByDefault
    private static final class Builder {
        /// Optional style sheet applied before mount.
        @Nullable StyleSheet styleSheet;
        /// Optional disabled state slot.
        @Nullable BooleanProp disabled;
        /// Optional opacity style slot.
        @Nullable FloatProp opacity;
        /// Optional normalized transform origin for scale and rotation.
        @Nullable Point transformOrigin;
        /// Optional accessible name slot.
        @Nullable Prop<@Nullable String> semanticName;
        /// Optional explicit semantic role override.
        @Nullable SemanticRole semanticRole;
        /// Optional secondary accessible description.
        @Nullable String semanticDescription;
        /// Optional semantic tree merge policy.
        @Nullable SemanticMergePolicy semanticMergePolicy;
        /// Whether this subtree is hidden from the merged accessibility tree.
        boolean semanticInvisible;
        /// Optional widget-level standard semantic action bindings.
        @Unmodifiable List<SemanticActionEntry> semanticActions = List.of();
        /// Optional widget-level custom semantic action bindings.
        @Unmodifiable List<CustomActionModEntry> customSemanticActions = List.of();
        /// Marks the node as sensitive for privacy handling.
        boolean sensitive;
        /// Opts the node out of inherited redaction reasons.
        boolean unredacted;
        /// Optional automation tag.
        @Nullable String tag;
        /// Optional focus handle attachment.
        @Nullable FocusHandle focusHandle;
        /// Optional focus scope policy.
        @Nullable FocusScopeConfig focusScope;
        /// Optional focused value entries.
        @Unmodifiable Map<FocusedValueKey<?>, Object> focusedValues = Map.of();
        /// Optional access-key mnemonic sequence.
        @Nullable String accessKey;
        /// Marks this node as an access-key scope boundary.
        boolean accessKeyScope;
        /// Optional keyboard accelerator bindings.
        @Unmodifiable List<AcceleratorEntry> accelerators = List.of();
        /// Whether to cache the static subtree raster.
        boolean cacheStaticRaster;
        /// Optional enter presence transition.
        @Nullable PresenceTransition enterTransition;
        /// Optional exit presence transition.
        @Nullable PresenceTransition exitTransition;
        /// Optional shared element specification.
        @Nullable SharedElementSpec sharedElement;
        /// Optional layout animation specification.
        @Nullable LayoutAnimationSpec layoutAnimation;
        /// Optional pointer event listeners.
        @Unmodifiable List<EventEntry<PointerEvent>> pointerListeners = List.of();
        /// Optional key event listeners.
        @Unmodifiable List<EventEntry<KeyEvent>> keyListeners = List.of();
        /// Optional read-only post-route pointer observers.
        @Unmodifiable List<Consumer<RoutedEventContext<PointerEvent>>> pointerObservers = List.of();
        /// Optional read-only post-route key observers.
        @Unmodifiable List<Consumer<RoutedEventContext<KeyEvent>>> keyObservers = List.of();
        /// Optional read-only post-route navigation observers.
        @Unmodifiable List<Consumer<RoutedEventContext<UINavigationEvent>>> navigationObservers = List.of();
        /// Optional raw gamepad button listeners.
        @Unmodifiable List<EventEntry<GamepadButtonEvent>> gamepadButtonListeners = List.of();
        /// Optional raw gamepad axis listeners.
        @Unmodifiable List<EventEntry<GamepadAxisEvent>> gamepadAxisListeners = List.of();
        /// Optional bring-into-view handler.
        @Nullable Consumer<BringIntoViewEvent> onBringIntoView;
        /// Optional four-phase nested scroll connection.
        @Nullable NestedScrollConnection nestedScrollConnection;
        /// Optional effective-viewport listener.
        @Nullable Consumer<EffectiveViewport> onEffectiveViewportChanged;
        /// Optional shortcut-override negotiation handler.
        @Nullable Consumer<ShortcutOverrideEvent> onShortcutOverride;
        /// Optional pre-mount fixed size override.
        @Nullable Size fixedSize;
        /// Optional non-rectangular hit mask evaluated in local bounds coordinates.
        @Nullable HitShape hitShape;
        /// Optional device-agnostic outward logical hit expansion.
        @Nullable Insets hitInsets;
        /// Optional static or reactive widget-level animation toggle.
        @Nullable BooleanProp animationsEnabled;
        /// Optional ambient transaction policy override.
        @Nullable TransactionPolicy transactionPolicy;
        /// Optional foreground activation callbacks executed with each active scope.
        @Unmodifiable List<Consumer<EffectScope>> whenActiveListeners = List.of();
        /// Zero-wrapper directives applied in registration order after standard modifiers.
        @Unmodifiable List<WidgetDirective> directives = List.of();

        /// Builds an immutable snapshot from the current builder fields.
        WidgetModifiers build() {
            return new WidgetModifiers(this);
        }
    }

    /// Optional style sheet applied before mount.
    private final @Nullable StyleSheet styleSheet;
    /// Optional disabled state slot.
    private final @Nullable BooleanProp disabled;
    /// Optional opacity style slot.
    private final @Nullable FloatProp opacity;
    /// Optional normalized transform origin for scale and rotation.
    private final @Nullable Point transformOrigin;
    /// Optional accessible name slot.
    private final @Nullable Prop<@Nullable String> semanticName;
    /// Optional explicit semantic role override.
    private final @Nullable SemanticRole semanticRole;
    /// Optional secondary accessible description.
    private final @Nullable String semanticDescription;
    /// Optional semantic tree merge policy.
    private final @Nullable SemanticMergePolicy semanticMergePolicy;
    /// Whether this subtree is hidden from the merged accessibility tree.
    private final boolean semanticInvisible;
    /// Optional widget-level standard semantic action bindings.
    private final @Unmodifiable List<SemanticActionEntry> semanticActions;
    /// Optional widget-level custom semantic action bindings.
    private final @Unmodifiable List<CustomActionModEntry> customSemanticActions;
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
    private final @Unmodifiable List<EventEntry<PointerEvent>> pointerListeners;
    /// Optional key event listeners.
    private final @Unmodifiable List<EventEntry<KeyEvent>> keyListeners;
    /// Optional read-only post-route pointer observers.
    private final @Unmodifiable List<Consumer<RoutedEventContext<PointerEvent>>> pointerObservers;
    /// Optional read-only post-route key observers.
    private final @Unmodifiable List<Consumer<RoutedEventContext<KeyEvent>>> keyObservers;
    /// Optional read-only post-route navigation observers.
    private final @Unmodifiable List<Consumer<RoutedEventContext<UINavigationEvent>>> navigationObservers;
    /// Optional raw gamepad button listeners.
    private final @Unmodifiable List<EventEntry<GamepadButtonEvent>> gamepadButtonListeners;
    /// Optional raw gamepad axis listeners.
    private final @Unmodifiable List<EventEntry<GamepadAxisEvent>> gamepadAxisListeners;
    /// Optional bring-into-view handler.
    private final @Nullable Consumer<BringIntoViewEvent> onBringIntoView;
    /// Optional four-phase nested scroll connection.
    private final @Nullable NestedScrollConnection nestedScrollConnection;
    /// Optional effective-viewport listener.
    private final @Nullable Consumer<EffectiveViewport> onEffectiveViewportChanged;
    /// Optional shortcut-override negotiation handler.
    private final @Nullable Consumer<ShortcutOverrideEvent> onShortcutOverride;
    /// Optional pre-mount fixed size override.
    private final @Nullable Size fixedSize;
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
    /// Zero-wrapper directives applied in registration order after standard modifiers.
    private final @Unmodifiable List<WidgetDirective> directives;

    /// Copies all fields from {@code builder}.
    private WidgetModifiers(Builder builder) {
        this.styleSheet = builder.styleSheet;
        this.disabled = builder.disabled;
        this.opacity = builder.opacity;
        this.transformOrigin = builder.transformOrigin;
        this.semanticName = builder.semanticName;
        this.semanticRole = builder.semanticRole;
        this.semanticDescription = builder.semanticDescription;
        this.semanticMergePolicy = builder.semanticMergePolicy;
        this.semanticInvisible = builder.semanticInvisible;
        this.semanticActions = builder.semanticActions;
        this.customSemanticActions = builder.customSemanticActions;
        this.sensitive = builder.sensitive;
        this.unredacted = builder.unredacted;
        this.tag = builder.tag;
        this.focusHandle = builder.focusHandle;
        this.focusScope = builder.focusScope;
        this.focusedValues = builder.focusedValues;
        this.accessKey = builder.accessKey;
        this.accessKeyScope = builder.accessKeyScope;
        this.accelerators = builder.accelerators;
        this.cacheStaticRaster = builder.cacheStaticRaster;
        this.enterTransition = builder.enterTransition;
        this.exitTransition = builder.exitTransition;
        this.sharedElement = builder.sharedElement;
        this.layoutAnimation = builder.layoutAnimation;
        this.pointerListeners = builder.pointerListeners;
        this.keyListeners = builder.keyListeners;
        this.pointerObservers = builder.pointerObservers;
        this.keyObservers = builder.keyObservers;
        this.navigationObservers = builder.navigationObservers;
        this.gamepadButtonListeners = builder.gamepadButtonListeners;
        this.gamepadAxisListeners = builder.gamepadAxisListeners;
        this.onBringIntoView = builder.onBringIntoView;
        this.nestedScrollConnection = builder.nestedScrollConnection;
        this.onEffectiveViewportChanged = builder.onEffectiveViewportChanged;
        this.onShortcutOverride = builder.onShortcutOverride;
        this.fixedSize = builder.fixedSize;
        this.hitShape = builder.hitShape;
        this.hitInsets = builder.hitInsets;
        this.animationsEnabled = builder.animationsEnabled;
        this.transactionPolicy = builder.transactionPolicy;
        this.whenActiveListeners = builder.whenActiveListeners;
        this.directives = builder.directives;
    }

    /// Initializes a mutable copy containing all fields of {@code this}.
    private Builder toBuilder() {
        var b = new Builder();
        b.styleSheet = styleSheet;
        b.disabled = disabled;
        b.opacity = opacity;
        b.transformOrigin = transformOrigin;
        b.semanticName = semanticName;
        b.semanticRole = semanticRole;
        b.semanticDescription = semanticDescription;
        b.semanticMergePolicy = semanticMergePolicy;
        b.semanticInvisible = semanticInvisible;
        b.semanticActions = semanticActions;
        b.customSemanticActions = customSemanticActions;
        b.sensitive = sensitive;
        b.unredacted = unredacted;
        b.tag = tag;
        b.focusHandle = focusHandle;
        b.focusScope = focusScope;
        b.focusedValues = focusedValues;
        b.accessKey = accessKey;
        b.accessKeyScope = accessKeyScope;
        b.accelerators = accelerators;
        b.cacheStaticRaster = cacheStaticRaster;
        b.enterTransition = enterTransition;
        b.exitTransition = exitTransition;
        b.sharedElement = sharedElement;
        b.layoutAnimation = layoutAnimation;
        b.pointerListeners = pointerListeners;
        b.keyListeners = keyListeners;
        b.pointerObservers = pointerObservers;
        b.keyObservers = keyObservers;
        b.navigationObservers = navigationObservers;
        b.gamepadButtonListeners = gamepadButtonListeners;
        b.gamepadAxisListeners = gamepadAxisListeners;
        b.onBringIntoView = onBringIntoView;
        b.nestedScrollConnection = nestedScrollConnection;
        b.onEffectiveViewportChanged = onEffectiveViewportChanged;
        b.onShortcutOverride = onShortcutOverride;
        b.fixedSize = fixedSize;
        b.hitShape = hitShape;
        b.hitInsets = hitInsets;
        b.animationsEnabled = animationsEnabled;
        b.transactionPolicy = transactionPolicy;
        b.whenActiveListeners = whenActiveListeners;
        b.directives = directives;
        return b;
    }

    /// Appends a registration without changing earlier modifier snapshots.
    private static <T> @Unmodifiable List<T> append(List<T> list, T item) {
        if (list.isEmpty()) return List.of(item);
        var next = new ArrayList<T>(list.size() + 1);
        next.addAll(list);
        next.add(item);
        return List.copyOf(next);
    }

    /// Returns a copy with {@code styleSheet}.
    public WidgetModifiers withStyle(StyleSheet styleSheet) {
        var b = toBuilder();
        b.styleSheet = Objects.requireNonNull(styleSheet, "styleSheet");
        return b.build();
    }

    /// Returns a copy with {@code disabled}.
    public WidgetModifiers withDisabled(BooleanProp disabled) {
        var b = toBuilder();
        b.disabled = Objects.requireNonNull(disabled, "disabled");
        return b.build();
    }

    /// Returns a copy with {@code opacity}.
    public WidgetModifiers withOpacity(FloatProp opacity) {
        var b = toBuilder();
        b.opacity = Objects.requireNonNull(opacity, "opacity");
        return b.build();
    }

    /// Returns a copy with normalized {@code transformOrigin} for scale and rotation.
    public WidgetModifiers withTransformOrigin(@Nullable Point transformOrigin) {
        if (transformOrigin != null && (!Float.isFinite(transformOrigin.x()) || !Float.isFinite(transformOrigin.y()))) {
            throw new IllegalArgumentException("Non-finite transform origin");
        }
        var b = toBuilder();
        b.transformOrigin = transformOrigin;
        return b.build();
    }

    /// Returns a copy with {@code semanticName}.
    public WidgetModifiers withSemanticName(Prop<@Nullable String> semanticName) {
        var b = toBuilder();
        b.semanticName = Objects.requireNonNull(semanticName, "semanticName");
        return b.build();
    }

    /// Returns a copy overriding the semantic role.
    public WidgetModifiers withSemanticRole(@Nullable SemanticRole role) {
        var b = toBuilder();
        b.semanticRole = role;
        return b.build();
    }

    /// Returns a copy setting the secondary accessible description.
    public WidgetModifiers withSemanticDescription(@Nullable String description) {
        var b = toBuilder();
        b.semanticDescription = description;
        return b.build();
    }

    /// Returns a copy configuring descendant semantic merging or clearing.
    public WidgetModifiers withSemanticMergePolicy(SemanticMergePolicy policy) {
        var b = toBuilder();
        b.semanticMergePolicy = Objects.requireNonNull(policy, "policy");
        return b.build();
    }

    /// Returns a copy toggling visibility in the merged accessibility tree.
    public WidgetModifiers withSemanticInvisible(boolean hidden) {
        var b = toBuilder();
        b.semanticInvisible = hidden;
        return b.build();
    }

    /// Returns a copy appending a widget-level semantic action handler.
    public WidgetModifiers withSemanticAction(SemanticAction action, SemanticActionHandler handler) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(handler, "handler");
        var b = toBuilder();
        b.semanticActions = append(semanticActions, new SemanticActionEntry(action, handler));
        return b.build();
    }

    /// Returns a copy appending a custom semantic action entry.
    public WidgetModifiers withCustomSemanticAction(String id, String label,
                                                    @Nullable BooleanSupplier enabled, Runnable handler) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(handler, "handler");
        var b = toBuilder();
        b.customSemanticActions = append(customSemanticActions, new CustomActionModEntry(id, label, enabled, handler));
        return b.build();
    }

    /// Returns a copy with {@code sensitive}.
    public WidgetModifiers withSensitive(boolean sensitive) {
        var b = toBuilder();
        b.sensitive = sensitive;
        return b.build();
    }

    /// Returns a copy with {@code unredacted}.
    public WidgetModifiers withUnredacted(boolean unredacted) {
        var b = toBuilder();
        b.unredacted = unredacted;
        return b.build();
    }

    /// Returns a copy with automation {@code tag}.
    public WidgetModifiers withTag(String tag) {
        var b = toBuilder();
        b.tag = Objects.requireNonNull(tag, "tag");
        return b.build();
    }

    /// Returns a copy with {@code focusHandle}.
    public WidgetModifiers withFocusHandle(@Nullable FocusHandle focusHandle) {
        var b = toBuilder();
        b.focusHandle = focusHandle;
        return b.build();
    }

    /// Returns a copy with {@code focusScope}, preserving any previously assigned navigation group
    /// when {@code focusScope} does not specify one.
    public WidgetModifiers withFocusScope(FocusScopeConfig focusScope) {
        Objects.requireNonNull(focusScope, "focusScope");
        var b = toBuilder();
        b.focusScope = focusScope.navigationGroup() == null
                && this.focusScope != null && this.focusScope.navigationGroup() != null
                ? focusScope.withNavigationGroup(this.focusScope.navigationGroup())
                : focusScope;
        return b.build();
    }

    /// Returns a copy assigning or clearing a declarative {@link NavigationGroupId} on {@code focusScope}.
    public WidgetModifiers withNavigationGroup(@Nullable NavigationGroupId group) {
        FocusScopeConfig base = focusScope == null ? FocusScopeConfig.DEFAULT : focusScope;
        var b = toBuilder();
        b.focusScope = base.withNavigationGroup(group);
        return b.build();
    }

    /// Returns a copy adding a {@link FocusedValueKey} binding.
    public <T> WidgetModifiers withFocusedValue(FocusedValueKey<T> key, T value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        var next = new LinkedHashMap<FocusedValueKey<?>, Object>(focusedValues);
        next.put(key, value);
        var b = toBuilder();
        b.focusedValues = Map.copyOf(next);
        return b.build();
    }

    /// Returns a copy with {@code accessKey}.
    public WidgetModifiers withAccessKey(@Nullable String accessKey) {
        var b = toBuilder();
        b.accessKey = accessKey;
        return b.build();
    }

    /// Returns a copy with {@code accessKeyScope}.
    public WidgetModifiers withAccessKeyScope(boolean accessKeyScope) {
        var b = toBuilder();
        b.accessKeyScope = accessKeyScope;
        return b.build();
    }

    /// Returns a copy appending an accelerator binding.
    public WidgetModifiers withAccelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                                           Runnable action) {
        return withAccelerator(accelerator, enabled, action, null);
    }

    /// Returns a copy appending an accelerator binding with an optional prefix-hint description.
    public WidgetModifiers withAccelerator(KeyboardAccelerator accelerator, @Nullable BooleanSupplier enabled,
                                           Runnable action, @Nullable String description) {
        var b = toBuilder();
        b.accelerators = append(accelerators, new AcceleratorEntry(
                Objects.requireNonNull(accelerator, "accelerator"), null, enabled, action, description));
        return b.build();
    }

    /// Returns a copy appending a platform-resolved {@link StandardShortcut} binding.
    public WidgetModifiers withStandardShortcut(StandardShortcut shortcut, @Nullable BooleanSupplier enabled,
                                                Runnable action, @Nullable String description) {
        var b = toBuilder();
        b.accelerators = append(accelerators, new AcceleratorEntry(
                null, Objects.requireNonNull(shortcut, "shortcut"), enabled, action, description));
        return b.build();
    }

    /// Returns a copy with {@code cacheStaticRaster}.
    public WidgetModifiers withCacheStaticRaster(boolean cacheStaticRaster) {
        var b = toBuilder();
        b.cacheStaticRaster = cacheStaticRaster;
        return b.build();
    }

    /// Returns a copy with {@code enterTransition}.
    public WidgetModifiers withEnterTransition(@Nullable PresenceTransition enterTransition) {
        var b = toBuilder();
        b.enterTransition = enterTransition;
        return b.build();
    }

    /// Returns a copy with {@code exitTransition}.
    public WidgetModifiers withExitTransition(@Nullable PresenceTransition exitTransition) {
        var b = toBuilder();
        b.exitTransition = exitTransition;
        return b.build();
    }

    /// Returns a copy with {@code sharedElement}.
    public WidgetModifiers withSharedElement(@Nullable SharedElementSpec sharedElement) {
        var b = toBuilder();
        b.sharedElement = sharedElement;
        return b.build();
    }

    /// Returns a copy with {@code layoutAnimation}.
    public WidgetModifiers withLayoutAnimation(@Nullable LayoutAnimationSpec layoutAnimation) {
        var b = toBuilder();
        b.layoutAnimation = layoutAnimation;
        return b.build();
    }

    /// Returns a copy appending a pointer event listener.
    public WidgetModifiers withPointerListener(EventPhase phase, Consumer<RoutedEventContext<PointerEvent>> listener) {
        var b = toBuilder();
        b.pointerListeners = append(pointerListeners, new EventEntry<>(phase, listener));
        return b.build();
    }

    /// Returns a copy appending a key event listener.
    public WidgetModifiers withKeyListener(EventPhase phase, Consumer<RoutedEventContext<KeyEvent>> listener) {
        var b = toBuilder();
        b.keyListeners = append(keyListeners, new EventEntry<>(phase, listener));
        return b.build();
    }

    /// Returns a copy appending a read-only post-route pointer observer.
    public WidgetModifiers withPointerObserver(Consumer<RoutedEventContext<PointerEvent>> listener) {
        Objects.requireNonNull(listener, "listener");
        var b = toBuilder();
        b.pointerObservers = append(pointerObservers, listener);
        return b.build();
    }

    /// Returns a copy appending a read-only post-route key observer.
    public WidgetModifiers withKeyObserver(Consumer<RoutedEventContext<KeyEvent>> listener) {
        Objects.requireNonNull(listener, "listener");
        var b = toBuilder();
        b.keyObservers = append(keyObservers, listener);
        return b.build();
    }

    /// Returns a copy appending a read-only post-route navigation observer.
    public WidgetModifiers withNavigationObserver(Consumer<RoutedEventContext<UINavigationEvent>> listener) {
        Objects.requireNonNull(listener, "listener");
        var b = toBuilder();
        b.navigationObservers = append(navigationObservers, listener);
        return b.build();
    }

    /// Returns a copy appending a raw gamepad button listener.
    public WidgetModifiers withGamepadButtonListener(EventPhase phase,
                                                     Consumer<RoutedEventContext<GamepadButtonEvent>> listener) {
        var b = toBuilder();
        b.gamepadButtonListeners = append(gamepadButtonListeners, new EventEntry<>(phase, listener));
        return b.build();
    }

    /// Returns a copy appending a raw gamepad axis listener.
    public WidgetModifiers withGamepadAxisListener(EventPhase phase,
                                                   Consumer<RoutedEventContext<GamepadAxisEvent>> listener) {
        var b = toBuilder();
        b.gamepadAxisListeners = append(gamepadAxisListeners, new EventEntry<>(phase, listener));
        return b.build();
    }

    /// Returns a copy with {@code onBringIntoView}.
    public WidgetModifiers withOnBringIntoView(@Nullable Consumer<BringIntoViewEvent> handler) {
        var b = toBuilder();
        b.onBringIntoView = handler;
        return b.build();
    }

    /// Returns a copy with {@code nestedScrollConnection}.
    public WidgetModifiers withNestedScroll(@Nullable NestedScrollConnection connection) {
        var b = toBuilder();
        b.nestedScrollConnection = connection;
        return b.build();
    }

    /// Returns a copy with {@code onEffectiveViewportChanged}.
    public WidgetModifiers withOnEffectiveViewportChanged(@Nullable Consumer<EffectiveViewport> listener) {
        var b = toBuilder();
        b.onEffectiveViewportChanged = listener;
        return b.build();
    }

    /// Returns a copy with {@code onShortcutOverride}.
    public WidgetModifiers withOnShortcutOverride(@Nullable Consumer<ShortcutOverrideEvent> handler) {
        var b = toBuilder();
        b.onShortcutOverride = handler;
        return b.build();
    }

    /// Returns a copy with exact pre-mount {@code fixedSize}.
    public WidgetModifiers withFixedSize(@Nullable Size fixedSize) {
        var b = toBuilder();
        b.fixedSize = fixedSize;
        return b.build();
    }

    /// Returns a copy with non-rectangular local {@code hitShape}.
    public WidgetModifiers withHitShape(@Nullable HitShape shape) {
        var b = toBuilder();
        b.hitShape = shape;
        return b.build();
    }

    /// Returns a copy with device-agnostic outward logical {@code hitInsets}.
    public WidgetModifiers withHitInsets(@Nullable Insets expansion) {
        var b = toBuilder();
        b.hitInsets = expansion;
        return b.build();
    }

    /// Returns a copy with widget-level {@code animationsEnabled} override.
    public WidgetModifiers withAnimationsEnabled(@Nullable BooleanProp animationsEnabled) {
        var b = toBuilder();
        b.animationsEnabled = animationsEnabled;
        return b.build();
    }

    /// Returns a copy with ambient {@code transactionPolicy}.
    public WidgetModifiers withTransactionPolicy(@Nullable TransactionPolicy transactionPolicy) {
        var b = toBuilder();
        b.transactionPolicy = transactionPolicy;
        return b.build();
    }

    /// Returns a copy appending a foreground activation listener.
    public WidgetModifiers withWhenActive(Consumer<EffectScope> setup) {
        Objects.requireNonNull(setup, "setup");
        var b = toBuilder();
        b.whenActiveListeners = append(whenActiveListeners, setup);
        return b.build();
    }

    /// Returns a copy appending a zero-wrapper {@link WidgetDirective}; returns {@code this} for {@link WidgetDirective#EMPTY}.
    public WidgetModifiers withDirective(WidgetDirective directive) {
        Objects.requireNonNull(directive, "directive");
        if (directive == WidgetDirective.EMPTY) return this;
        var b = toBuilder();
        b.directives = append(directives, directive);
        return b.build();
    }

    /// Applies all configured modifiers to a freshly materialized {@code target} widget, followed by directives.
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void applyTo(Widget target) {
        if (this == EMPTY) return;
        if (styleSheet != null || opacity != null || transformOrigin != null) {
            var local = target.localStyle();
            if (local == StyleSheet.EMPTY && opacity == null && transformOrigin == null) {
                target.style(styleSheet);
            } else {
                target.style(b -> {
                    b.include(local);
                    if (styleSheet != null) b.include(styleSheet);
                    if (opacity != null) opacity.bindStyle(b, StyleKey.OPACITY);
                    if (transformOrigin != null) b.transformOrigin(transformOrigin);
                });
            }
        }
        if (fixedSize != null) target.fixedSize(fixedSize.width(), fixedSize.height());
        if (disabled != null) disabled.apply(target, target::disabled);
        if (semanticName != null) semanticName.apply(target, target::semanticName);
        if (semanticRole != null) target.semanticRole(semanticRole);
        if (semanticDescription != null) target.semanticDescription(semanticDescription);
        if (semanticMergePolicy != null) target.semanticMergePolicy(semanticMergePolicy);
        if (semanticInvisible) target.semanticInvisible(true);
        for (int i = 0; i < semanticActions.size(); i++) {
            var entry = semanticActions.get(i);
            target.onSemanticAction(entry.action(), entry.handler());
        }
        for (int i = 0; i < customSemanticActions.size(); i++) {
            var entry = customSemanticActions.get(i);
            target.customSemanticAction(entry.id(), entry.label(), entry.enabled(), entry.handler());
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
        for (var p : pointerObservers) target.onPointerObserved(p);
        for (var k : keyObservers) target.onKeyObserved(k);
        for (var n : navigationObservers) target.onNavigationObserved(n);
        for (var b : gamepadButtonListeners) target.onGamepadButton(b.phase(), b.listener());
        for (var a : gamepadAxisListeners) target.onGamepadAxis(a.phase(), a.listener());
        if (onBringIntoView != null) target.onBringIntoView(onBringIntoView);
        if (nestedScrollConnection != null) target.nestedScrollConnection(nestedScrollConnection);
        if (onEffectiveViewportChanged != null) target.onEffectiveViewportChanged(onEffectiveViewportChanged);
        if (onShortcutOverride != null) target.onShortcutOverride(onShortcutOverride);
        if (hitShape != null) target.hitShape(hitShape);
        if (hitInsets != null) target.hitInsets(hitInsets);
        if (transactionPolicy != null) target.transactionPolicy(transactionPolicy);
        if (animationsEnabled != null) animationsEnabled.apply(target, target::animationsEnabled);
        for (int i = 0; i < whenActiveListeners.size(); i++) {
            target.whenActive(whenActiveListeners.get(i));
        }
        // Apply directives last so they observe styles, tags, listeners, and focus handles.
        for (int i = 0; i < directives.size(); i++) {
            directives.get(i).attach(target);
        }
    }
}
