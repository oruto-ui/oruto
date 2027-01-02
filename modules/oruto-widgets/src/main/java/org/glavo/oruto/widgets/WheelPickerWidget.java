package org.glavo.oruto.widgets;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.SpringState;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleBuilder;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemeMotion;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Inertial snap-to-item vertical drum selector supporting circular wrap-around, center highlight
/// band, edge fade/scale perspective, pointer drag/fling physics, mouse wheel, keyboard navigation,
/// hardware rotary detents, and zero-list-allocation integer ranges.
///
/// Registers a single {@link FrameTicker} strictly during active spring settling and detaches it
/// immediately upon rest or under {@link ThemeMotion#REDUCED} / disabled animations.
@NotNullByDefault
public final class WheelPickerWidget<T> extends ThemedControl<WheelPickerWidget<T>> implements FocusEditable {
    /// Default number of visible symmetrical rows.
    public static final int DEFAULT_VISIBLE_COUNT = 5;
    /// Default row height in dp for compact and comfortable densities.
    public static final float DEFAULT_ITEM_HEIGHT_COMFORTABLE = 36f;
    /// Default row height in dp for touch density.
    public static final float DEFAULT_ITEM_HEIGHT_TOUCH = 44f;
    /// Maximum number of cached shaped text layouts retained per wheel.
    private static final int MAX_LABEL_CACHE_ENTRIES = 64;
    /// Pointer travel threshold in dp distinguishing a row tap from a drag gesture.
    private static final float TOUCH_SLOP_DP = 6f;
    /// Ballistic deceleration constant in items per second squared.
    private static final float DECEL_ITEMS_PER_SEC2 = 24f;
    /// Maximum ballistic velocity magnitude considered on fling release (items/sec).
    private static final float MAX_FLING_VELOCITY = 28f;
    /// Critically damped spring tuned for item-index settling (`damping = 2 * sqrt(stiffness)`).
    private static final SpringSpec SNAP_SPRING = new SpringSpec(
            320f, (float) (2.0 * Math.sqrt(320.0)), 1f, 0.002f);
    /// Default grab/grabbing cursor stylesheet.
    private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB)
            .pseudo(PseudoState.PRESSED, p -> p.cursor(CursorShape.GRABBING)).build();
    /// Immutable gamepad hint declarations published when focused.
    private static final @Unmodifiable List<GamepadHint> GAMEPAD_HINTS = List.of(
            GamepadHint.of(UINavigationAction.CONFIRM, "Adjust"),
            GamepadHint.of(UINavigationAction.UP, "Previous"),
            GamepadHint.of(UINavigationAction.DOWN, "Next"));

    /// LRU cache key identifying one shaped row layout.
    @NotNullByDefault
    private record LabelCacheKey(int index, int fontSizeBits, int weight) {}

    /// Immutable backing items in list mode, or {@code null} in zero-allocation range mode.
    private final @Nullable @Unmodifiable List<T> items;
    /// Label projection in list mode, or {@code null} in range mode.
    private final @Nullable Function<T, String> labelFn;
    /// Inclusive lower bound in integer range mode.
    private final int rangeMin;
    /// Formatter in integer range mode, or {@code null} in list mode.
    private final @Nullable IntFunction<String> rangeFormatter;
    /// Total selectable item count (`>= 1`).
    private final int itemCount;
    /// Local index state for uncontrolled instances.
    private final @Nullable IntSignal localIndex;
    /// Authoritative zero-based selected index source.
    private final ReadableIntSignal selectedIndexSignal;
    /// Listener notified when the committed zero-based index changes.
    private IntConsumer onSelect;
    /// Optional explicit accessible name fallback before user overrides.
    private @Nullable String defaultAccessibleName;
    /// Number of visible rows (odd integer `>= 3`).
    private int visibleCount = DEFAULT_VISIBLE_COUNT;
    /// Explicit row height override in dp, or {@code Float.NaN} for density-aware default.
    private float explicitItemHeight = Float.NaN;
    /// Minimum preferred width in dp.
    private float minWidth = 72f;
    /// Whether scrolling wraps seamlessly modulo {@link #itemCount}.
    private boolean wrapAround;
    /// Whether off-center rows scale and attenuate opacity with distance from center.
    private boolean perspective = true;
    /// Whether the center selection band is drawn.
    private boolean showSelectionBand = true;
    /// Control size tier influencing typography and horizontal padding.
    private ControlSize size = ControlSize.M;
    /// Whether unfocused mouse wheel events adjust the picker.
    private WheelFocusPolicy wheelFocusPolicy = WheelFocusPolicy.STRONG_FOCUS;

    /// Last canonical index observed from {@link #selectedIndexSignal} or committed by this widget.
    private int lastCommittedIndex;
    /// Continuous virtual item position currently rendered (equals committed index when settled).
    private float virtualOffset;
    /// Accumulated fractional rotary detents pending a whole-step commit.
    private float pendingRotaryDetents;
    /// Pointer id currently dragging, or `-1` when idle.
    private int activePointer = -1;
    /// Local Y coordinate where the current drag started.
    private float dragStartY;
    /// Virtual offset captured when the current drag started.
    private float dragStartOffset;
    /// Last pointer Y coordinate sampled during drag.
    private float lastDragY;
    /// Monotonic timestamp (ns) of the last pointer drag sample.
    private long lastDragNanos;
    /// Smoothed pointer velocity in items per second (positive = advancing toward higher indices).
    private float dragVelocityItemsPerSec;
    /// Whether the active pointer has exceeded {@link #TOUCH_SLOP_DP}.
    private boolean pointerMoved;
    /// Lazily attached ticker active strictly while a settling spring is running.
    private @Nullable WheelTicker ticker;
    /// Whether the running spring should commit its target index on settle (true for drag fling).
    private boolean commitOnSettle;
    /// Environment signature backing {@link #labelCache}.
    private int cacheSignature;
    /// Bounded access-order LRU cache of shaped row labels avoiding per-frame text shaping.
    private final LinkedHashMap<LabelCacheKey, TextLayoutResult> labelCache =
            new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<LabelCacheKey, TextLayoutResult> eldest) {
                    return size() > MAX_LABEL_CACHE_ENTRIES;
                }
            };

    /// Constructs a wheel picker in either list or zero-allocation integer range mode.
    private WheelPickerWidget(@Nullable @Unmodifiable List<T> items,
                              @Nullable Function<T, String> labelFn,
                              int rangeMin,
                              @Nullable IntFunction<String> rangeFormatter,
                              int itemCount,
                              @Nullable IntSignal localIndex,
                              ReadableIntSignal selectedIndexSignal,
                              IntConsumer onSelect) {
        super(new Behavior<>(), new DefaultSkin<>());
        if (itemCount <= 0) {
            throw new IllegalArgumentException("itemCount must be >= 1: " + itemCount);
        }
        this.items = items;
        this.labelFn = labelFn;
        this.rangeMin = rangeMin;
        this.rangeFormatter = rangeFormatter;
        this.itemCount = itemCount;
        this.localIndex = localIndex;
        this.selectedIndexSignal = Objects.requireNonNull(selectedIndexSignal, "selectedIndexSignal");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.lastCommittedIndex = canonicalize(selectedIndexSignal.peek());
        this.virtualOffset = this.lastCommittedIndex;
        focusable(true);
        focusedValue(FocusedValues.GAMEPAD_HINTS, GAMEPAD_HINTS);
        onNavigation(EventPhase.AT_TARGET, this::handleNavigation);
    }

    /// Creates an uncontrolled wheel picker over {@code items} starting at {@code initialIndex}.
    public static <T> WheelPickerWidget<T> of(List<T> items, Function<T, String> label, int initialIndex) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(label, "label");
        if (items.isEmpty()) throw new IllegalArgumentException("items must not be empty");
        List<T> copy = List.copyOf(items);
        int clamped = Math.clamp(initialIndex, 0, copy.size() - 1);
        IntSignal local = Signal.ofInt(clamped);
        return new WheelPickerWidget<>(copy, label, 0, null, copy.size(), local, local, _ -> {});
    }

    /// Creates a controlled wheel picker bound to zero-based {@code selectedIndex}.
    public static <T> WheelPickerWidget<T> controlled(List<T> items, Function<T, String> label,
                                                      ReadableIntSignal selectedIndex, IntConsumer onSelect) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(selectedIndex, "selectedIndex");
        Objects.requireNonNull(onSelect, "onSelect");
        if (items.isEmpty()) throw new IllegalArgumentException("items must not be empty");
        List<T> copy = List.copyOf(items);
        return new WheelPickerWidget<>(copy, label, 0, null, copy.size(), null, selectedIndex, onSelect);
    }

    /// Creates a zero-list-allocation wheel picker over inclusive integer range `[min, max]`.
    ///
    /// {@code value} and {@code onChange} operate in actual integer domain values (`min..max`).
    public static WheelPickerWidget<Integer> range(int min, int max,
                                                   ReadableIntSignal value, IntConsumer onChange) {
        return range(min, max, value, onChange, Integer::toString);
    }

    /// Creates a zero-list-allocation wheel picker over inclusive integer range `[min, max]`
    /// with a custom label {@code formatter}.
    public static WheelPickerWidget<Integer> range(int min, int max,
                                                   ReadableIntSignal value, IntConsumer onChange,
                                                   IntFunction<String> formatter) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(onChange, "onChange");
        Objects.requireNonNull(formatter, "formatter");
        if (max < min) {
            throw new IllegalArgumentException("max must be >= min: " + min + ".." + max);
        }
        long countLong = (long) max - (long) min + 1L;
        if (countLong > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Integer range exceeds Integer.MAX_VALUE entries: " + countLong);
        }
        int count = (int) countLong;
        ReadableIntSignal indexView = new ReadableIntSignal() {
            @Override public int get() { return Math.clamp(value.get() - min, 0, count - 1); }
            @Override public int peek() { return Math.clamp(value.peek() - min, 0, count - 1); }
        };
        IntConsumer indexChange = idx -> onChange.accept(min + Math.clamp(idx, 0, count - 1));
        return new WheelPickerWidget<>(null, null, min, formatter, count, null, indexView, indexChange);
    }

    /// Supplies the default grab/grabbing cursor stylesheet.
    @Override
    protected StyleSheet defaultStyle() {
        return DEFAULT_STYLE;
    }

    /// Sets the number of visible rows (must be an odd integer `>= 3`).
    public WheelPickerWidget<T> visibleCount(int oddCount) {
        checkMutation();
        if (oddCount < 3 || (oddCount & 1) == 0) {
            throw new IllegalArgumentException("visibleCount must be an odd integer >= 3: " + oddCount);
        }
        if (visibleCount != oddCount) {
            visibleCount = oddCount;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Sets an explicit row height in logical dp (`NaN` restores density-aware default).
    public WheelPickerWidget<T> itemHeight(float dp) {
        checkMutation();
        if (!Float.isNaN(dp) && (!Float.isFinite(dp) || dp <= 0f)) {
            throw new IllegalArgumentException("itemHeight must be finite and > 0 (or NaN): " + dp);
        }
        explicitItemHeight = dp;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the minimum preferred width in logical dp.
    public WheelPickerWidget<T> minWidth(float dp) {
        checkMutation();
        if (!Float.isFinite(dp) || dp <= 0f) {
            throw new IllegalArgumentException("minWidth must be finite and > 0: " + dp);
        }
        minWidth = dp;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Enables or disables seamless circular wrap-around between the last and first item.
    public WheelPickerWidget<T> wrapAround(boolean wrap) {
        checkMutation();
        if (wrapAround != wrap) {
            wrapAround = wrap;
            int canonical = canonicalize(selectedIndexSignal.peek());
            if (!isSettling() && !isDragging()) {
                virtualOffset = canonical;
            }
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Enables or disables distance-based scale and opacity attenuation for off-center rows.
    public WheelPickerWidget<T> perspective(boolean enabled) {
        checkMutation();
        if (perspective != enabled) {
            perspective = enabled;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Shows or hides the center selection band.
    public WheelPickerWidget<T> showSelectionBand(boolean show) {
        checkMutation();
        if (showSelectionBand != show) {
            showSelectionBand = show;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Sets the control size tier.
    public WheelPickerWidget<T> size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        labelCache.clear();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Configures whether mouse-wheel events adjust this picker while unfocused.
    public WheelPickerWidget<T> wheelFocusPolicy(WheelFocusPolicy policy) {
        checkMutation();
        wheelFocusPolicy = Objects.requireNonNull(policy, "policy");
        return this;
    }

    /// Replaces the selection listener on uncontrolled or controlled pickers.
    public WheelPickerWidget<T> onSelect(IntConsumer listener) {
        checkMutation();
        this.onSelect = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Sets an internal default accessible name used when callers do not specify one.
    WheelPickerWidget<T> defaultAccessibleName(@Nullable String name) {
        this.defaultAccessibleName = name;
        return this;
    }

    /// Total number of selectable items.
    public int itemCount() {
        return itemCount;
    }

    /// Returns the number of visible rows.
    public int visibleCount() {
        return visibleCount;
    }

    /// Returns the explicit row height override in dp, or {@code Float.NaN} when density-driven.
    public float explicitItemHeight() {
        return explicitItemHeight;
    }

    /// Resolves the active row height in dp based on explicit override or active theme density.
    public float effectiveItemHeight() {
        if (Float.isFinite(explicitItemHeight)) {
            return explicitItemHeight;
        }
        return theme().density() == Density.TOUCH
                ? DEFAULT_ITEM_HEIGHT_TOUCH
                : DEFAULT_ITEM_HEIGHT_COMFORTABLE;
    }

    /// Minimum preferred width in dp.
    public float minWidth() {
        return minWidth;
    }

    /// Reports whether circular wrap-around is enabled.
    public boolean wrapAround() {
        return wrapAround;
    }

    /// Reports whether distance-based perspective scaling and fade are enabled.
    public boolean perspective() {
        return perspective;
    }

    /// Reports whether the center selection band is painted.
    public boolean showSelectionBand() {
        return showSelectionBand;
    }

    /// Configured control size tier.
    public ControlSize size() {
        return size;
    }

    /// Active mouse-wheel focus policy.
    public WheelFocusPolicy wheelFocusPolicy() {
        return wheelFocusPolicy;
    }

    /// Returns the current canonical zero-based selected index.
    public int selectedIndex() {
        return canonicalize(selectedIndexSignal.peek());
    }

    /// Returns the item at zero-based {@code index} (boxing only on demand in integer range mode).
    @SuppressWarnings("unchecked")
    public T itemAt(int index) {
        int canonical = Math.clamp(index, 0, itemCount - 1);
        if (items != null) {
            return items.get(canonical);
        }
        return (T) Integer.valueOf(rangeMin + canonical);
    }

    /// Returns the currently selected item.
    public T selectedItem() {
        return itemAt(selectedIndex());
    }

    /// Returns the display label at zero-based {@code index}.
    public String labelAt(int index) {
        int canonical = Math.clamp(index, 0, itemCount - 1);
        if (items != null && labelFn != null) {
            return Objects.requireNonNullElse(labelFn.apply(items.get(canonical)), "");
        }
        return Objects.requireNonNull(rangeFormatter).apply(rangeMin + canonical);
    }

    /// Returns the display label for the currently selected item (accessible value text).
    public String valueText() {
        return labelAt(selectedIndex());
    }

    /// Returns the current continuous floating-point virtual item offset.
    public float virtualOffset() {
        return virtualOffset;
    }

    /// Reports whether a pointer drag is currently active.
    public boolean isDragging() {
        return activePointer >= 0;
    }

    /// Reports whether an inertial spring settle animation is currently active.
    public boolean isSettling() {
        return ticker != null && ticker.isActive();
    }

    /// Reports whether the wheel is currently being dragged or settling.
    public boolean isAnimating() {
        return isDragging() || isSettling();
    }

    /// Returns the current number of cached shaped row labels (bounded by {@value #MAX_LABEL_CACHE_ENTRIES}).
    public int labelCacheSize() {
        return labelCache.size();
    }

    /// Moves selection to {@code index}, wrapping or clamping according to {@link #wrapAround()}.
    public void selectIndex(int index) {
        selectIndex(index, true);
    }

    /// Moves selection to {@code index}, optionally animating {@link #virtualOffset}.
    public void selectIndex(int index, boolean animate) {
        if (isEffectivelyDisabled()) return;
        float targetVirtual = resolveTargetVirtual(virtualOffset, index);
        int canonical = canonicalize(index);
        boolean changed = canonical != lastCommittedIndex;
        if (changed) {
            commitIndex(canonical);
        }
        if (animate && canAnimate() && Math.abs(targetVirtual - virtualOffset) > 0.002f) {
            startSpring(targetVirtual, 0f, false);
        } else {
            stopTicker();
            virtualOffset = canonical;
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Advances selection by {@code delta} rows relative to the current index.
    public void step(int delta) {
        if (delta == 0 || isEffectivelyDisabled()) return;
        int cur = selectedIndex();
        int nextRaw = cur + delta;
        int nextCanonical = canonicalize(nextRaw);
        float targetVirtual;
        if (wrapAround) {
            float base = (isSettling() && ticker != null && !commitOnSettle) ? ticker.target() : cur;
            targetVirtual = base + delta;
        } else {
            if (nextCanonical == cur && Math.abs(virtualOffset - cur) <= 0.002f) {
                return;
            }
            targetVirtual = nextCanonical;
        }
        if (nextCanonical != lastCommittedIndex) {
            commitIndex(nextCanonical);
        }
        if (canAnimate()) {
            startSpring(targetVirtual, 0f, false);
        } else {
            stopTicker();
            virtualOffset = nextCanonical;
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Returns a cached shaped layout for {@code index}, avoiding per-frame shaping during scroll physics.
    public @Nullable TextLayoutResult labelLayout(int index, float fontSize, int weight) {
        int canonical = Math.clamp(index, 0, itemCount - 1);
        var env = environment();
        @Nullable var fontManager = env.get(Environment.FONT_MANAGER);
        long fontRev = fontManager == null ? 0L : fontManager.revision();
        @Nullable var fonts = env.containsLocal(Environment.FONTS) ? env.get(Environment.FONTS) : null;
        int sig = Objects.hash(
                env.get(Environment.WRITING_MODE),
                Float.floatToRawIntBits(env.get(Environment.TEXT_SCALE)),
                env.get(Environment.LOCALE),
                System.identityHashCode(fontManager),
                fontRev,
                fonts);
        if (sig != cacheSignature) {
            labelCache.clear();
            cacheSignature = sig;
        }
        var key = new LabelCacheKey(canonical, Float.floatToRawIntBits(fontSize), weight);
        @Nullable TextLayoutResult cached = labelCache.get(key);
        if (cached != null) return cached;
        @Nullable TextLayoutResult shaped = shapeText(
                labelAt(canonical), weight, environment().get(Environment.WRITING_MODE), fontSize);
        if (shaped != null) {
            labelCache.put(key, shaped);
        }
        return shaped;
    }

    @Override
    public boolean supportsEditMode(@Nullable PartId part) {
        return part == null && !isEffectivelyDisabled();
    }

    @Override
    public boolean handleEditStep(@Nullable PartId part, int delta) {
        if (!supportsEditMode(part)) return false;
        step(delta);
        return true;
    }

    @Override
    public boolean handleRotaryDelta(@Nullable PartId part, float deltaDetents) {
        if (!supportsEditMode(part) || !Float.isFinite(deltaDetents)) return false;
        if (deltaDetents == 0f) return true;
        pendingRotaryDetents += deltaDetents;
        int wholeSteps = (int) pendingRotaryDetents;
        if (wholeSteps != 0) {
            pendingRotaryDetents -= wholeSteps;
            step(wholeSteps);
        } else {
            float preview = lastCommittedIndex + pendingRotaryDetents;
            virtualOffset = wrapAround ? preview : Math.clamp(preview, 0f, itemCount - 1);
            markDirty(DirtyDomain.PAINT);
        }
        return true;
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.SLIDER;
    }

    @Override
    public @Nullable String semanticName() {
        @Nullable String explicit = super.semanticName();
        return explicit != null ? explicit : (defaultAccessibleName != null ? defaultAccessibleName : "Wheel picker");
    }

    @Override
    public Double semanticValueMin() {
        return 0.0;
    }

    @Override
    public Double semanticValueMax() {
        return (double) Math.max(0, itemCount - 1);
    }

    @Override
    public Double semanticValueNow() {
        return (double) selectedIndex();
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    @Override
    protected void onMount() {
        super.onMount();
        lastCommittedIndex = canonicalize(selectedIndexSignal.peek());
        virtualOffset = lastCommittedIndex;
        watchPaint(() -> {
            int external = canonicalize(selectedIndexSignal.get());
            if (external != lastCommittedIndex && !isDragging() && !(isSettling() && commitOnSettle)) {
                float targetVirtual = resolveTargetVirtual(virtualOffset, external);
                lastCommittedIndex = external;
                if (canAnimate()) {
                    startSpring(targetVirtual, 0f, false);
                } else {
                    stopTicker();
                    virtualOffset = external;
                }
            }
        });
    }

    @Override
    protected void onUnmount() {
        activePointer = -1;
        pendingRotaryDetents = 0f;
        stopTicker();
        super.onUnmount();
    }

    /// Handles gamepad directional navigation actions (`UP` / `DOWN`).
    private void handleNavigation(RoutedEventContext<org.glavo.oruto.core.input.UINavigationEvent> cx) {
        if (cx.isDefaultPrevented() || isEffectivelyDisabled()) return;
        var e = cx.event();
        if (!e.isPressedOrRepeat()) return;
        switch (e.action()) {
            case UP -> {
                step(-e.stepCount());
                cx.preventDefault();
            }
            case DOWN -> {
                step(e.stepCount());
                cx.preventDefault();
            }
            default -> {}
        }
    }

    /// Wraps modulo {@link #itemCount} when circular or clamps to `[0, itemCount - 1]`.
    private int canonicalize(int rawIndex) {
        return wrapAround
                ? Math.floorMod(rawIndex, itemCount)
                : Math.clamp(rawIndex, 0, itemCount - 1);
    }

    /// Chooses the shortest continuous virtual target offset corresponding to {@code targetIndex}.
    private float resolveTargetVirtual(float fromVirtual, int targetIndex) {
        int canonical = canonicalize(targetIndex);
        if (!wrapAround) return canonical;
        float currentMod = wrapMod(fromVirtual);
        float diff = canonical - currentMod;
        float half = itemCount * 0.5f;
        if (diff > half) diff -= itemCount;
        else if (diff < -half) diff += itemCount;
        return fromVirtual + diff;
    }

    /// Wraps a floating-point virtual offset into `[0, itemCount)`.
    private float wrapMod(float value) {
        float mod = value % itemCount;
        return mod < 0f ? mod + itemCount : mod;
    }

    /// Reports whether widget animations and active theme motion allow spring animation.
    private boolean canAnimate() {
        return isMounted() && animationsEnabled() && Theme.from(environment()).motion() != ThemeMotion.REDUCED;
    }

    /// Commits {@code canonical} to local state and notifies {@link #onSelect}.
    private void commitIndex(int canonical) {
        lastCommittedIndex = canonical;
        pendingRotaryDetents = 0f;
        if (localIndex != null) {
            localIndex.set(canonical);
        }
        onSelect.accept(canonical);
    }

    /// Applies rubber-band damping beyond `[0, itemCount - 1]` when wrap-around is disabled.
    private float clampOrRubberBand(float raw) {
        if (wrapAround) return raw;
        float max = itemCount - 1;
        if (raw < 0f) {
            return -rubberBand(-raw);
        }
        if (raw > max) {
            return max + rubberBand(raw - max);
        }
        return raw;
    }

    /// Soft hyperbolic resistance curve capped at {@code 0.65} items.
    private static float rubberBand(float overshoot) {
        return 0.65f * (1f - 1f / (1f + overshoot * 1.4f));
    }

    /// Computes the ballistic target index after pointer release using deceleration friction.
    private int ballisticTargetIndex(float startOffset, float velocityItemsPerSec) {
        float clampedVel = Math.clamp(velocityItemsPerSec, -MAX_FLING_VELOCITY, MAX_FLING_VELOCITY);
        float travel = (clampedVel * Math.abs(clampedVel)) / (2f * DECEL_ITEMS_PER_SEC2);
        int rounded = Math.round(startOffset + travel);
        return wrapAround ? rounded : Math.clamp(rounded, 0, itemCount - 1);
    }

    /// Launches or retargets the single lazily registered {@link WheelTicker}.
    private void startSpring(float targetVirtual, float initialVelocity, boolean commitOnRest) {
        if (!canAnimate()) {
            stopTicker();
            int canonical = canonicalize(Math.round(targetVirtual));
            virtualOffset = canonical;
            if (commitOnRest && canonical != lastCommittedIndex) {
                commitIndex(canonical);
            }
            markDirty(DirtyDomain.PAINT);
            return;
        }
        if (ticker == null) {
            ticker = new WheelTicker();
            var scope = mountScope();
            scope.onDispose(() -> {
                if (ticker != null) {
                    ticker.stop();
                    ticker = null;
                }
            });
            runtime().addTicker(scope, ticker);
        }
        this.commitOnSettle = commitOnRest;
        ticker.start(virtualOffset, initialVelocity, targetVirtual, runtime().frameTimeNanos());
        runtime().notifyTickerActive();
        markDirty(DirtyDomain.PAINT);
    }

    /// Stops any active spring ticker without altering {@link #virtualOffset}.
    private void stopTicker() {
        commitOnSettle = false;
        if (ticker != null) {
            ticker.stop();
        }
    }

    /// Shared row-painting utility usable by both the default skin and theme-specific skins.
    public void paintRows(Canvas canvas, Rect box, Color centerInk, Color outerInk,
                          float centerFontSize, float outerFontSize,
                          int centerWeight, int outerWeight) {
        if (box.isEmpty()) return;
        float itemH = effectiveItemHeight();
        int half = visibleCount / 2;
        int center = Math.round(virtualOffset);
        float halfSpan = Math.max(1f, half);
        canvas.withClip(box, clipped -> {
            for (int r = center - half - 1; r <= center + half + 1; r++) {
                float dist = r - virtualOffset;
                float absDist = Math.abs(dist);
                if (absDist > half + 1.05f) continue;
                int dataIdx = wrapAround ? Math.floorMod(r, itemCount) : r;
                if (dataIdx < 0 || dataIdx >= itemCount) continue;

                boolean isCenter = absDist < 0.5f;
                float fontSize = isCenter ? centerFontSize : outerFontSize;
                int weight = isCenter ? centerWeight : outerWeight;
                @Nullable TextLayoutResult shaped = labelLayout(dataIdx, fontSize, weight);
                if (shaped == null) continue;

                float t = Math.min(1f, absDist / halfSpan);
                float alpha = perspective ? (1f - Math.min(1f, absDist / (halfSpan + 0.5f)) * 0.72f) : 1f;
                float scale = perspective ? (1f - t * 0.18f) : 1f;
                Color baseInk = isCenter ? centerInk : outerInk;
                Color rowInk = Color.of(baseInk.space(), baseInk.c0(), baseInk.c1(), baseInk.c2(),
                        Math.clamp(baseInk.alpha() * alpha, 0f, 1f));
                float cy = box.centerY() + dist * itemH;
                float cx = box.centerX();
                if (perspective && Math.abs(scale - 1f) > 0.005f) {
                    Affine xf = Affine.translate(cx, cy)
                            .multiply(Affine.scale(scale, scale))
                            .multiply(Affine.translate(-cx, -cy));
                    clipped.withTransform(xf, c -> c.drawGlyphRuns(
                            shaped.glyphRuns(),
                            cx - shaped.extent().width() * 0.5f,
                            cy - shaped.extent().height() * 0.5f,
                            Brush.solid(rowInk)));
                } else {
                    clipped.drawGlyphRuns(
                            shaped.glyphRuns(),
                            cx - shaped.extent().width() * 0.5f,
                            cy - shaped.extent().height() * 0.5f,
                            Brush.solid(rowInk));
                }
            }
        });
    }

    /// Computes preferred widget dimensions measuring the visible window height and widest nearby label.
    public LayoutMetrics measurePreferred(BoxConstraints limits, float fontSize, int weight) {
        float itemH = effectiveItemHeight();
        float prefH = itemH * visibleCount;
        float maxLabelW = 0f;
        int cur = selectedIndex();
        int sampleStart = Math.max(0, cur - 3);
        int sampleEnd = Math.min(itemCount - 1, cur + 3);
        for (int i = sampleStart; i <= sampleEnd; i++) {
            @Nullable TextLayoutResult shaped = labelLayout(i, fontSize, weight);
            float w = shaped == null ? labelAt(i).length() * (fontSize * 0.6f) : shaped.extent().width();
            if (w > maxLabelW) maxLabelW = w;
        }
        float prefW = Math.max(minWidth, maxLabelW + 28f);
        var constrained = limits.constrain(new Size(prefW, prefH));
        return LayoutMetrics.of(constrained.width(), constrained.height());
    }

    /// Lazily driven critically damped spring ticker active strictly while settling.
    @NotNullByDefault
    private final class WheelTicker implements FrameTicker {
        /// Active oscillator while running.
        private @Nullable SpringState spring;
        /// Previous monotonic frame timestamp in nanoseconds.
        private long lastNanos = Long.MIN_VALUE;

        void start(float from, float velocity, float target, long nowNanos) {
            spring = new SpringState(SNAP_SPRING, from, velocity, target);
            lastNanos = nowNanos;
        }

        void stop() {
            spring = null;
            lastNanos = Long.MIN_VALUE;
        }

        float target() {
            return spring == null ? virtualOffset : spring.target();
        }

        @Override
        public boolean isActive() {
            return spring != null && isMounted() && canAnimate();
        }

        @Override
        public void tick(long frameTimeNanos) {
            var active = spring;
            if (active == null) return;
            var guard = mountGuard();
            if (!canAnimate()) {
                float target = active.target();
                stop();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    finish(target);
                });
                return;
            }
            float dt = lastNanos == Long.MIN_VALUE ? 1f / 60f
                    : Math.min(0.05f, Math.max(0L, frameTimeNanos - lastNanos) * 1e-9f);
            lastNanos = frameTimeNanos;
            virtualOffset = active.advance(dt);
            if (active.isAtRest()) {
                float target = active.target();
                boolean shouldCommit = commitOnSettle;
                stop();
                commitOnSettle = false;
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive() || isDragging() || isSettling()) return;
                    completeSettle(target, shouldCommit);
                });
            } else {
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    markDirty(DirtyDomain.PAINT);
                });
            }
        }

        private void finish(float targetVirtual) {
            boolean shouldCommit = commitOnSettle;
            stop();
            commitOnSettle = false;
            completeSettle(targetVirtual, shouldCommit);
        }

        private void completeSettle(float targetVirtual, boolean shouldCommit) {
            int canonical = canonicalize(Math.round(targetVirtual));
            virtualOffset = canonical;
            if (shouldCommit && canonical != lastCommittedIndex) {
                commitIndex(canonical);
            }
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Pointer drag/fling, row tap, mouse wheel, keyboard, and semantic action behavior.
    @NotNullByDefault
    private static final class Behavior<T> implements ControlBehavior<WheelPickerWidget<T>> {
        @Override
        public void pointer(WheelPickerWidget<T> c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (c.isEffectivelyDisabled()) return;
            @Nullable var geom = c.layoutGeometry();
            float localY = geom == null ? e.y() : e.y() - geom.logicalBounds().y();
            float boxH = geom == null ? c.effectiveItemHeight() * c.visibleCount : geom.logicalBounds().height();
            float itemH = Math.max(1f, c.effectiveItemHeight());
            var dispatcher = c.runtime().inputDispatcher();

            switch (e.action()) {
                case DOWN -> {
                    if (e.button() > 1 || c.activePointer >= 0) return;
                    c.focusManager().requestFocus(new FocusTarget(c), FocusOrigin.POINTER);
                    c.stopTicker();
                    c.activePointer = e.pointerId();
                    c.dragStartY = localY;
                    c.dragStartOffset = c.virtualOffset;
                    c.lastDragY = localY;
                    c.lastDragNanos = e.timestampNanos();
                    c.dragVelocityItemsPerSec = 0f;
                    c.pointerMoved = false;
                    dispatcher.setPointerCapture(c.activePointer, c, null);
                    c.setPseudoState(PseudoState.PRESSED, true);
                    cx.preventDefault();
                }
                case MOVE -> {
                    if (e.pointerId() != c.activePointer) return;
                    float travel = Math.abs(localY - c.dragStartY);
                    if (travel >= TOUCH_SLOP_DP) c.pointerMoved = true;
                    long dt = e.timestampNanos() - c.lastDragNanos;
                    if (dt > 0L) {
                        float instVel = ((c.lastDragY - localY) / itemH) / (dt * 1e-9f);
                        c.dragVelocityItemsPerSec = c.dragVelocityItemsPerSec * 0.35f + instVel * 0.65f;
                        c.lastDragNanos = e.timestampNanos();
                    }
                    c.lastDragY = localY;
                    if (c.pointerMoved) {
                        float rawOffset = c.dragStartOffset + (c.dragStartY - localY) / itemH;
                        c.virtualOffset = c.clampOrRubberBand(rawOffset);
                        c.markDirty(DirtyDomain.PAINT);
                    }
                    cx.preventDefault();
                }
                case UP -> {
                    if (e.pointerId() != c.activePointer) return;
                    dispatcher.releasePointerCapture(c.activePointer);
                    c.activePointer = -1;
                    c.setPseudoState(PseudoState.PRESSED, false);
                    if (!c.pointerMoved) {
                        int deltaRows = Math.round((localY - boxH * 0.5f) / itemH);
                        if (deltaRows != 0) {
                            c.step(deltaRows);
                        } else if (Math.abs(c.virtualOffset - c.lastCommittedIndex) > 0.002f) {
                            c.startSpring(c.lastCommittedIndex, 0f, false);
                        }
                    } else {
                        int target = c.ballisticTargetIndex(c.virtualOffset, c.dragVelocityItemsPerSec);
                        c.startSpring(target, c.dragVelocityItemsPerSec, true);
                    }
                    c.dragVelocityItemsPerSec = 0f;
                    cx.preventDefault();
                }
                case CANCEL -> {
                    if (e.pointerId() != c.activePointer) return;
                    dispatcher.releasePointerCapture(c.activePointer);
                    c.activePointer = -1;
                    c.setPseudoState(PseudoState.PRESSED, false);
                    c.dragVelocityItemsPerSec = 0f;
                    c.startSpring(c.lastCommittedIndex, 0f, false);
                }
                case SCROLL -> {
                    float dy = e.scrollDeltaY();
                    if (dy == 0f) return;
                    boolean focused = c.hasPseudoState(PseudoState.FOCUSED)
                            || c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
                    if (c.wheelFocusPolicy == WheelFocusPolicy.STRONG_FOCUS && !focused) return;
                    c.step(dy > 0f ? 1 : -1);
                    cx.preventDefault();
                    cx.stopPropagation();
                }
                default -> {}
            }
        }

        @Override
        public void key(WheelPickerWidget<T> c, RoutedEventContext<KeyEvent> cx) {
            var e = cx.event();
            if (c.isEffectivelyDisabled() || (e.action() != KeyAction.DOWN && e.action() != KeyAction.REPEAT)) return;
            switch (e.physicalKey()) {
                case UP -> { c.step(-1); cx.preventDefault(); }
                case DOWN -> { c.step(1); cx.preventDefault(); }
                case PAGE_UP -> { c.step(-c.visibleCount); cx.preventDefault(); }
                case PAGE_DOWN -> { c.step(c.visibleCount); cx.preventDefault(); }
                case HOME -> { c.selectIndex(0); cx.preventDefault(); }
                case END -> { c.selectIndex(c.itemCount - 1); cx.preventDefault(); }
                default -> {}
            }
        }

        @Override
        public boolean perform(WheelPickerWidget<T> c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (c.isEffectivelyDisabled()) return false;
            return switch (action) {
                case INCREMENT -> { c.step(1); yield true; }
                case DECREMENT -> { c.step(-1); yield true; }
                case SET_VALUE -> {
                    if (value instanceof Number n) {
                        c.selectIndex(n.intValue());
                        yield true;
                    }
                    yield false;
                }
                default -> false;
            };
        }
    }

    /// Default Spectrum 2 wheel skin featuring a tinted center capsule band and edge perspective fade.
    @NotNullByDefault
    private static final class DefaultSkin<T> implements ControlSkin<WheelPickerWidget<T>> {
        @Override
        public LayoutMetrics measure(WheelPickerWidget<T> c, LayoutContext cx, BoxConstraints limits) {
            var theme = Theme.from(c.environment());
            float fontSize = theme.fontSize(c.size());
            return c.measurePreferred(limits, fontSize, 600);
        }

        @Override
        public void paint(WheelPickerWidget<T> c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = Theme.from(c.environment());
            var p = theme.palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
            boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
            float itemH = c.effectiveItemHeight();

            if (c.showSelectionBand()) {
                var band = new Rect(box.x() + 2f, box.centerY() - itemH * 0.5f,
                        Math.max(0f, box.width() - 4f), itemH);
                var pill = RoundedRect.of(band, CornerRadii.all(theme.metrics().radiusMd()));
                canvas.fillRoundedRect(pill, Brush.solid(disabled ? p.surfaceSubtle() : p.selectionFill()));
                if (hc) {
                    canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                }
            }

            float fontSize = theme.fontSize(c.size());
            Color centerInk = disabled ? p.textDisabled() : p.textPrimary();
            Color outerInk = disabled ? p.textDisabled() : p.textSecondary();
            c.paintRows(canvas, box, centerInk, outerInk, fontSize, Math.max(11f, fontSize - 1f), 600, 400);

            if (focused) {
                c.paintFocusRing(canvas, box, theme.metrics().radiusMd(), null);
            }
        }
    }
}
