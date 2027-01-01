package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.interaction.MutableInteractionSource;
import org.glavo.oruto.core.interaction.PressInteraction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.ThemeMotion;
import org.glavo.oruto.theme.material3.M3Indication;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.ThemedControl;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;

/// Material Design 3 Expressive button group supporting Standard inline neighbor spring compression,
/// Connected pill corner morphing, single/multi/action selection modes, keyboard navigation, RTL,
/// accessibility semantics, and optional overflow menu handling.
///
/// @param <K> stable item key type
@NotNullByDefault
public final class M3ButtonGroupWidget<K> extends ThemedControl<M3ButtonGroupWidget<K>> {
    /// Part identity for the optional trailing overflow menu trigger button.
    static final PartId OVERFLOW_PART = PartId.of("Overflow");
    /// Minimum logical width of a single item in dp when compressing neighbors.
    private static final float MIN_ITEM_WIDTH = 40f;
    /// Inline horizontal padding on each side of an item caption.
    private static final float ITEM_INLINE_PAD = 16f;
    /// Gap between icon and label inside an item.
    private static final float ICON_GAP = 8f;
    /// Maximum inline press expansion fraction for Expressive standard groups.
    private static final float EXPANSION_RATIO = 0.15f;

    /// Visual arrangement (`STANDARD` or `CONNECTED`).
    private M3ButtonGroupVariant variant;
    /// Selection cardinality (`NONE`, `SINGLE`, or `MULTI`).
    private M3ButtonGroupSelectionMode selectionMode;
    /// Immutable item descriptors displayed by this group.
    private @Unmodifiable List<M3ButtonGroupItem<K>> items;
    /// Stable per-item part identities aligned with {@link #items}.
    private @Unmodifiable List<PartId> parts;
    /// Optional reactive single-selection source.
    private @Nullable ReadableSignal<K> singleSelected;
    /// Optional callback invoked on single selection change.
    private @Nullable Consumer<K> onSingleSelect;
    /// Optional reactive multi-selection source.
    private @Nullable ReadableSignal<Set<K>> multiSelected;
    /// Optional callback invoked on multi selection change.
    private @Nullable Consumer<Set<K>> onMultiSelect;
    /// Optional action callback invoked for {@link M3ButtonGroupSelectionMode#NONE}.
    private @Nullable Consumer<K> onAction;
    /// Control size tier.
    private ControlSize size = ControlSize.M;
    /// Container emphasis style (`FILL`, `QUIET` tonal, or `OUTLINE`).
    private ControlStyle controlStyle = ControlStyle.FILL;
    /// Whether to prepend a checkmark glyph on selected items.
    private boolean showSelectedCheckmark;
    /// Whether constrained layouts collapse trailing items into an overflow menu.
    private boolean overflowMenu;
    /// Reactive open state of the optional overflow menu popup.
    private final BooleanSignal overflowOpen = Signal.ofBoolean(false);
    /// Lazily attached popup container used only when {@link #overflowMenu} is enabled.
    private @Nullable ShowWidget overflowOverlay;
    /// Current item index holding pointer/keyboard press, or `-1`.
    private int pressedIndex = -1;
    /// Most recently pressed index retained while the expansion spring settles back to `0f`.
    private int activeExpansionIndex = -1;
    /// Pointer id currently capturing a press, or `-1`.
    private int capturedPointer = -1;
    /// Index of the focused item for roving keyboard navigation, or `-1`.
    private int focusedIndex = -1;
    /// Number of items currently visible inline before any overflow trigger.
    private int visibleCount;
    /// Cached base item widths computed in the latest layout pass.
    private float[] baseWidths = new float[0];
    /// Cached rendered item rects (including active spring expansion/compression).
    private Rect[] itemRects = new Rect[0];
    /// Cached rendered corner radii per visible item.
    private CornerRadii[] itemRadii = new CornerRadii[0];
    /// Cached bounds of the optional overflow trigger button, or empty when hidden.
    private Rect overflowRect = Rect.EMPTY;
    /// Shared interaction source driving MD3 ripples and state layers across segments.
    private final MutableInteractionSource interactionSource = MutableInteractionSource.create();
    /// Open press interactions keyed by pointer id.
    private final Map<Integer, PressInteraction.Press> activePresses = new HashMap<>(2);
    /// Attached Material 3 indication presenter, or `null` when detached.
    private @Nullable M3Indication.Instance indication;
    /// Spring animating inline neighbor expansion/compression for Expressive standard groups.
    private final SpringDriver expansionDriver = Material3MotionScheme.springDriver(DirtyDomain.PAINT);
    /// Per-item corner morph springs keyed by item index.
    private final List<SpringDriver> innerCornerSprings = new ArrayList<>();
    /// Per-item outer corner morph springs keyed by item index.
    private final List<SpringDriver> outerCornerSprings = new ArrayList<>();
    /// Cached shaped item captions aligned with {@link #items}.
    private @Nullable TextLayoutResult[] captions = new TextLayoutResult[0];
    /// Last environment snapshot fingerprint invalidating {@link #captions}.
    private float lastCaptionHeight = Float.NaN;

    /// Constructs a new Material 3 Expressive button group widget.
    M3ButtonGroupWidget(M3ButtonGroupVariant variant,
                        M3ButtonGroupSelectionMode selectionMode,
                        List<M3ButtonGroupItem<K>> items) {
        super(new Behavior<>(), new Skin<>());
        this.variant = Objects.requireNonNull(variant, "variant");
        this.selectionMode = Objects.requireNonNull(selectionMode, "selectionMode");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.parts = buildParts(this.items.size());
        this.visibleCount = this.items.size();
        this.baseWidths = new float[this.items.size()];
        this.itemRects = new Rect[this.items.size()];
        this.itemRadii = new CornerRadii[this.items.size()];
        this.captions = new TextLayoutResult[this.items.size()];
        for (int i = 0; i < this.items.size(); i++) {
            itemRects[i] = Rect.EMPTY;
            itemRadii[i] = CornerRadii.ZERO;
            innerCornerSprings.add(Material3MotionScheme.springDriver(DirtyDomain.PAINT));
            outerCornerSprings.add(Material3MotionScheme.springDriver(DirtyDomain.PAINT));
        }
        focusable(false);
        style(s -> s.cursor(org.glavo.oruto.spi.surface.CursorShape.POINTER));
    }

    /// Creates a standard action button group.
    public static <K> M3ButtonGroupWidget<K> standard(List<M3ButtonGroupItem<K>> items, Consumer<K> onAction) {
        var widget = new M3ButtonGroupWidget<>(M3ButtonGroupVariant.STANDARD, M3ButtonGroupSelectionMode.NONE, items);
        widget.onAction = Objects.requireNonNull(onAction, "onAction");
        return widget;
    }

    /// Creates a connected single-selection button group.
    public static <K> M3ButtonGroupWidget<K> connectedSingle(List<M3ButtonGroupItem<K>> items,
                                                             ReadableSignal<K> selected,
                                                             Consumer<K> onSelect) {
        var widget = new M3ButtonGroupWidget<>(M3ButtonGroupVariant.CONNECTED, M3ButtonGroupSelectionMode.SINGLE, items);
        widget.singleSelected = Objects.requireNonNull(selected, "selected");
        widget.onSingleSelect = Objects.requireNonNull(onSelect, "onSelect");
        return widget;
    }

    /// Creates a connected multi-selection button group.
    public static <K> M3ButtonGroupWidget<K> connectedMulti(List<M3ButtonGroupItem<K>> items,
                                                            ReadableSignal<Set<K>> selected,
                                                            Consumer<Set<K>> onSelect) {
        var widget = new M3ButtonGroupWidget<>(M3ButtonGroupVariant.CONNECTED, M3ButtonGroupSelectionMode.MULTI, items);
        widget.multiSelected = Objects.requireNonNull(selected, "selected");
        widget.onMultiSelect = Objects.requireNonNull(onSelect, "onSelect");
        return widget;
    }

    /// Builds stable part identities for {@code count} items.
    private static @Unmodifiable List<PartId> buildParts(int count) {
        var list = new ArrayList<PartId>(count);
        for (int i = 0; i < count; i++) {
            list.add(PartId.of("Item" + i));
        }
        return List.copyOf(list);
    }

    /// Sets the visual variant (`STANDARD` or `CONNECTED`).
    public M3ButtonGroupWidget<K> variant(M3ButtonGroupVariant value) {
        checkMutation();
        if (variant != Objects.requireNonNull(value, "value")) {
            variant = value;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Configures single-selection binding and callback.
    public M3ButtonGroupWidget<K> singleSelection(ReadableSignal<K> selected, Consumer<K> onSelect) {
        checkMutation();
        selectionMode = M3ButtonGroupSelectionMode.SINGLE;
        singleSelected = Objects.requireNonNull(selected, "selected");
        onSingleSelect = Objects.requireNonNull(onSelect, "onSelect");
        multiSelected = null;
        onMultiSelect = null;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Configures multi-selection binding and callback.
    public M3ButtonGroupWidget<K> multiSelection(ReadableSignal<Set<K>> selected, Consumer<Set<K>> onSelect) {
        checkMutation();
        selectionMode = M3ButtonGroupSelectionMode.MULTI;
        multiSelected = Objects.requireNonNull(selected, "selected");
        onMultiSelect = Objects.requireNonNull(onSelect, "onSelect");
        singleSelected = null;
        onSingleSelect = null;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Configures action-mode callback.
    public M3ButtonGroupWidget<K> actionHandler(Consumer<K> handler) {
        checkMutation();
        selectionMode = M3ButtonGroupSelectionMode.NONE;
        onAction = Objects.requireNonNull(handler, "handler");
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Sets the control size tier.
    public M3ButtonGroupWidget<K> size(ControlSize value) {
        checkMutation();
        if (size != Objects.requireNonNull(value, "value")) {
            size = value;
            lastCaptionHeight = Float.NaN;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Sets the container emphasis style (`FILL`, `QUIET` tonal, or `OUTLINE`).
    public M3ButtonGroupWidget<K> controlStyle(ControlStyle value) {
        checkMutation();
        if (controlStyle != Objects.requireNonNull(value, "value")) {
            controlStyle = value;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Toggles leading checkmark glyphs on selected items.
    public M3ButtonGroupWidget<K> showSelectedCheckmark(boolean enabled) {
        checkMutation();
        if (showSelectedCheckmark != enabled) {
            showSelectedCheckmark = enabled;
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Toggles collapsing constrained trailing items into an overflow menu trigger.
    public M3ButtonGroupWidget<K> overflowMenu(boolean enabled) {
        checkMutation();
        if (overflowMenu != enabled) {
            overflowMenu = enabled;
            if (enabled) {
                var overlay = ShowWidget.when(overflowOpen::get, this::buildOverflowPanel);
                overflowOverlay = overlay;
                replaceChildren(List.of(overlay));
            } else {
                overflowOpen.set(false);
                overflowOverlay = null;
                overflowRect = Rect.EMPTY;
                replaceChildren(List.of());
            }
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Returns the configured variant.
    public M3ButtonGroupVariant variant() { return variant; }

    /// Returns the configured selection mode.
    public M3ButtonGroupSelectionMode selectionMode() { return selectionMode; }

    /// Returns the immutable list of items.
    public @Unmodifiable List<M3ButtonGroupItem<K>> items() { return items; }

    /// Returns the configured size tier.
    public ControlSize size() { return size; }

    /// Returns the configured control style.
    public ControlStyle controlStyle() { return controlStyle; }

    /// Returns whether selected items show a leading checkmark.
    public boolean showsSelectedCheckmark() { return showSelectedCheckmark; }

    /// Returns whether overflow menu collapsing is enabled.
    public boolean hasOverflowMenu() { return overflowMenu; }

    /// Returns the number of items currently visible inline.
    public int visibleItemCount() { return visibleCount; }

    /// Returns the items currently collapsed into the overflow menu.
    public @Unmodifiable List<M3ButtonGroupItem<K>> overflowedItems() {
        if (!overflowMenu || visibleCount >= items.size()) return List.of();
        return List.copyOf(items.subList(visibleCount, items.size()));
    }

    /// Reports whether the overflow menu popup is currently open.
    public boolean isOverflowOpen() { return overflowOpen.peek(); }

    /// Opens the overflow menu popup if any items are overflowed.
    public void openOverflow() {
        if (overflowMenu && visibleCount < items.size() && !isEffectivelyDisabled()) {
            overflowOpen.set(true);
            markDirty(DirtyDomain.LAYOUT);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Closes the overflow menu popup.
    public void closeOverflow() {
        if (overflowOpen.peek()) {
            overflowOpen.set(false);
            markDirty(DirtyDomain.PAINT);
        }
    }

    /// Returns the logical bounds of item {@code index} from the latest layout/paint calculation.
    public Rect itemRect(int index) {
        if (index < 0 || index >= itemRects.length) return Rect.EMPTY;
        return itemRects[index];
    }

    /// Returns the corner radii currently rendered for item {@code index}.
    public CornerRadii itemCornerRadii(int index) {
        if (index < 0 || index >= itemRadii.length) return CornerRadii.ZERO;
        return itemRadii[index];
    }

    /// Returns whether the inline neighbor expansion spring currently holds an active animation ticker.
    public boolean hasActiveExpansionTicker() {
        return expansionDriver.isActive();
    }

    /// Returns whether item {@code index} is currently selected.
    public boolean isItemSelected(int index) {
        if (index < 0 || index >= items.size()) return false;
        K key = items.get(index).key();
        return switch (selectionMode) {
            case NONE -> false;
            case SINGLE -> singleSelected != null && Objects.equals(singleSelected.peek(), key);
            case MULTI -> multiSelected != null && multiSelected.peek().contains(key);
        };
    }

    /// Returns the {@link PartId} bound to item {@code index}.
    public PartId itemPart(int index) {
        return parts.get(index);
    }

    /// Returns whether this widget is mounted in an overlay state while the overflow popup is open.
    @Override
    public boolean isOverlay() {
        return overflowOpen.peek();
    }

    /// Dismisses the overflow menu when the user presses outside it.
    @Override
    public void onOutsidePress() {
        closeOverflow();
    }

    /// Subscribes to selection signals and attaches indication lifecycle.
    @Override
    protected void onMount() {
        super.onMount();
        indication = M3Indication.INSTANCE.attach(this, interactionSource);
        watchPaint(() -> {
            if (singleSelected != null) singleSelected.get();
            if (multiSelected != null) multiSelected.get();
        });
    }

    /// Releases active springs, press states, and indication registrations on unmount.
    @Override
    protected void onUnmount() {
        pressedIndex = -1;
        activeExpansionIndex = -1;
        capturedPointer = -1;
        activePresses.clear();
        interactionSource.reset();
        if (indication != null) {
            indication.detach();
            indication = null;
        }
        expansionDriver.detach();
        innerCornerSprings.forEach(SpringDriver::detach);
        outerCornerSprings.forEach(SpringDriver::detach);
        if (overflowOpen.peek()) {
            runtime().scheduleAfterCommit(() -> overflowOpen.set(false));
        }
        super.onUnmount();
    }

    /// Reports the group's semantic role (`RADIO_GROUP` for single selection, `GROUP` otherwise).
    @Override
    public SemanticRole semanticRole() {
        return selectionMode == M3ButtonGroupSelectionMode.SINGLE
                ? SemanticRole.RADIO_GROUP
                : SemanticRole.GROUP;
    }

    /// Reports selection and expansion flags per item part.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        if (part == null) return 0;
        if (part == OVERFLOW_PART) {
            return overflowOpen.peek() ? SemanticFlag.EXPANDED.mask() : 0;
        }
        int idx = parts.indexOf(part);
        if (idx >= 0 && isItemSelected(idx)) {
            return SemanticFlag.SELECTED.mask() | SemanticFlag.CHECKED.mask();
        }
        return 0;
    }

    /// Marks disabled items and all items under a disabled ancestor as unavailable.
    @Override
    public boolean isPartDisabled(PartId part) {
        if (SkinDrawing.isEffectivelyDisabled(this)) return true;
        if (part == OVERFLOW_PART) return visibleCount >= items.size();
        int idx = parts.indexOf(part);
        return idx < 0 || items.get(idx).disabled();
    }

    /// Exposes a single roving tab stop favoring the focused or selected item, else the first enabled item.
    @Override
    public boolean isTabStop(@Nullable PartId part) {
        if (part == null || SkinDrawing.isEffectivelyDisabled(this)) return false;
        if (part == OVERFLOW_PART) return overflowMenu && visibleCount < items.size() && firstEnabledIndex() < 0;
        int idx = parts.indexOf(part);
        if (idx < 0 || idx >= visibleCount || items.get(idx).disabled()) return false;
        if (focusedIndex >= 0 && focusedIndex < visibleCount && !items.get(focusedIndex).disabled()) {
            return idx == focusedIndex;
        }
        if (selectionMode == M3ButtonGroupSelectionMode.SINGLE) {
            for (int i = 0; i < visibleCount; i++) {
                if (!items.get(i).disabled() && isItemSelected(i)) {
                    return idx == i;
                }
            }
        }
        return idx == firstEnabledIndex();
    }

    /// Dynamic hit geometry allows pressed items in standard groups to reflect spring width updates.
    @Override
    public boolean hasDynamicHitGeometry() {
        return variant == M3ButtonGroupVariant.STANDARD;
    }

    /// Returns whether horizontal RTL layout direction is active.
    private boolean rtl() {
        return !isVerticalWriting() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Returns the index of the first enabled visible item, or `-1`.
    private int firstEnabledIndex() {
        for (int i = 0; i < visibleCount; i++) {
            if (!items.get(i).disabled()) return i;
        }
        return -1;
    }

    /// Returns the index of the last enabled visible item, or `-1`.
    private int lastEnabledIndex() {
        for (int i = visibleCount - 1; i >= 0; i--) {
            if (!items.get(i).disabled()) return i;
        }
        return -1;
    }

    /// Returns the active MD3 tokens for this widget.
    private Material3Tokens tokens() {
        return Material3Tokens.from(environment());
    }

    /// Computes MD3 interactive height honoring Expressive size tiers (`32 / 36 / 40 / 56 / 96`).
    private float targetHeight() {
        var tokens = tokens();
        int delta = switch (theme().density()) {
            case Density.COMPACT -> -8;
            case Density.COMFORTABLE -> 0;
            case Density.TOUCH -> 8;
        };
        float base;
        if (tokens.motion().expressive()) {
            base = switch (size) {
                case XS -> 32f;
                case S -> 36f;
                case M -> 40f;
                case L -> 56f;
                case XL -> 96f;
            };
        } else {
            base = switch (size) {
                case XS -> 32f;
                case S -> 36f;
                case M -> 40f;
                case L -> 44f;
                case XL -> 48f;
            };
        }
        return Math.max(24f, base + delta);
    }

    /// Returns the inter-item spacing in logical dp (`2dp` connected, `8dp` / `12dp` standard).
    private float itemGap() {
        if (variant == M3ButtonGroupVariant.CONNECTED) return 2f;
        return size == ControlSize.L || size == ControlSize.XL ? 12f : 8f;
    }

    /// Returns whether inline press expansion animations are permitted right now.
    private boolean canAnimateExpansion() {
        return variant == M3ButtonGroupVariant.STANDARD
                && !SkinDrawing.isEffectivelyDisabled(this)
                && animationsEnabled()
                && theme().motion() != ThemeMotion.REDUCED
                && tokens().motion().expressive()
                && tokens().motion() != Material3MotionScheme.REDUCED;
    }

    /// Returns whether connected corner morph animations are permitted right now.
    private boolean canAnimateCorners() {
        return !SkinDrawing.isEffectivelyDisabled(this)
                && animationsEnabled()
                && theme().motion() != ThemeMotion.REDUCED
                && tokens().motion() != Material3MotionScheme.REDUCED;
    }

    /// Computes and caches shaped captions when the size tier changes.
    private void ensureCaptions(float height) {
        if (lastCaptionHeight == height) return;
        lastCaptionHeight = height;
        var role = tokens().typography().labelLarge();
        for (int i = 0; i < items.size(); i++) {
            String text = items.get(i).label();
            captions[i] = text.isEmpty() ? null
                    : shapeText(text, role.fontWeight(), environment().get(Environment.WRITING_MODE),
                            role.fontSize(), role.lineHeight() / role.fontSize(), role.letterSpacing());
        }
    }

    /// Computes the natural inline width of item {@code index}.
    private float intrinsicItemWidth(int index, float height) {
        var item = items.get(index);
        float iconEdge = height >= 56f ? 24f : 18f;
        boolean hasIcon = item.icon() != null || item.selectedIcon() != null
                || (showSelectedCheckmark && selectionMode != M3ButtonGroupSelectionMode.NONE);
        @Nullable var caption = captions[index];
        float textW = caption == null ? 0f : caption.extent().width();
        float contentW = textW;
        if (hasIcon) contentW += iconEdge;
        if (hasIcon && textW > 0f) contentW += ICON_GAP;
        float pad = height >= 56f ? 24f : ITEM_INLINE_PAD;
        return Math.max(Math.max(MIN_ITEM_WIDTH, height), contentW + pad * 2f);
    }

    /// Activates item {@code index}, invoking action/single/multi callbacks as configured.
    private void activateItem(int index) {
        if (index < 0 || index >= items.size() || SkinDrawing.isEffectivelyDisabled(this)) return;
        var item = items.get(index);
        if (item.disabled()) return;
        K key = item.key();
        switch (selectionMode) {
            case NONE -> {
                if (onAction != null) onAction.accept(key);
            }
            case SINGLE -> {
                if (onSingleSelect != null && !isItemSelected(index)) {
                    onSingleSelect.accept(key);
                }
            }
            case MULTI -> {
                if (onMultiSelect != null && multiSelected != null) {
                    var next = new LinkedHashSet<>(multiSelected.peek());
                    if (!next.add(key)) next.remove(key);
                    onMultiSelect.accept(Collections.unmodifiableSet(next));
                }
            }
        }
        markDirty(DirtyDomain.PAINT);
    }

    /// Moves roving focus to the enabled item matching {@code targetIndex}.
    private void focusItem(int targetIndex) {
        if (targetIndex < 0 || targetIndex >= visibleCount || items.get(targetIndex).disabled()) return;
        focusedIndex = targetIndex;
        runtime().focusManager().requestFocus(new FocusTarget(this, parts.get(targetIndex)), true);
        markDirty(DirtyDomain.PAINT);
    }

    /// Moves roving focus relative to {@code current} by {@code step}, wrapping across enabled visible items.
    private void moveFocus(int current, int step) {
        if (visibleCount <= 0) return;
        int start = current < 0 || current >= visibleCount ? (step > 0 ? -1 : 0) : current;
        for (int i = 1; i <= visibleCount; i++) {
            int candidate = Math.floorMod(start + step * i, visibleCount);
            if (!items.get(candidate).disabled()) {
                focusItem(candidate);
                return;
            }
        }
    }

    /// Builds the overflow dropdown popup listing collapsed items.
    private Widget buildOverflowPanel() {
        var colors = tokens().colors();
        var col = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).gap(2f);
        var children = new ArrayList<Widget>();
        for (int i = visibleCount; i < items.size(); i++) {
            int index = i;
            var item = items.get(i);
            boolean selected = isItemSelected(index);
            var text = TextWidget.of(item.label());
            M3Typography.apply(text, t -> t.labelLarge());
            text.style(s -> s.bind(StyleKey.FOREGROUND, () -> {
                var c = Material3Tokens.from(environment()).colors();
                if (item.disabled() || SkinDrawing.isEffectivelyDisabled(this)) {
                    return withAlpha(c.onSurface(), 0.38f);
                }
                return selected ? c.primary() : c.onSurface();
            }));
            var row = BoxWidget.create().child(text);
            row.style(s -> s.paddingInline(16f).paddingBlock(10f)
                    .set(StyleKey.CORNER_RADII, CornerRadii.all(8f))
                    .bind(StyleKey.BACKGROUND, () -> selected
                    ? Brush.solid(Material3Tokens.from(environment()).colors().secondaryContainer())
                    : Brush.solid(Color.TRANSPARENT)));
            if (!item.disabled() && !SkinDrawing.isEffectivelyDisabled(this)) {
                row.use(M3Interactions.rippleActivate(() -> {
                    activateItem(index);
                    closeOverflow();
                }));
            }
            children.add(row);
        }
        col.children(children);
        var card = BoxWidget.create().child(col);
        card.style(s -> s.paddingInline(6f).paddingBlock(6f)
                .set(StyleKey.CORNER_RADII, CornerRadii.all(12f))
                .background(Brush.solid(colors.surfaceContainerHigh()))
                .shadow(Material3Elevation.shadow(colors, Material3Elevation.LEVEL_2)));
        return card;
    }

    /// Recomputes {@link #itemRects} applying Expressive inline neighbor compression while preserving total width.
    private void computeItemRects(Rect box, float expansion) {
        int n = visibleCount;
        if (n <= 0) return;
        float gap = itemGap();
        float height = box.height();
        boolean isRtl = rtl();

        float[] widths = new float[n];
        System.arraycopy(baseWidths, 0, widths, 0, n);

        int p = activeExpansionIndex;
        if (variant == M3ButtonGroupVariant.STANDARD && p >= 0 && p < n && n > 1 && expansion > 0f) {
            float desiredDelta = baseWidths[p] * EXPANSION_RATIO * expansion;
            if (p == 0) {
                float rightSlack = Math.max(0f, baseWidths[1] - Math.min(baseWidths[1], MIN_ITEM_WIDTH));
                float delta = Math.min(desiredDelta, rightSlack);
                widths[0] = baseWidths[0] + delta;
                widths[1] = baseWidths[1] - delta;
            } else if (p == n - 1) {
                float leftSlack = Math.max(0f, baseWidths[p - 1] - Math.min(baseWidths[p - 1], MIN_ITEM_WIDTH));
                float delta = Math.min(desiredDelta, leftSlack);
                widths[p] = baseWidths[p] + delta;
                widths[p - 1] = baseWidths[p - 1] - delta;
            } else {
                float leftSlack = Math.max(0f, baseWidths[p - 1] - Math.min(baseWidths[p - 1], MIN_ITEM_WIDTH));
                float rightSlack = Math.max(0f, baseWidths[p + 1] - Math.min(baseWidths[p + 1], MIN_ITEM_WIDTH));
                float delta = Math.min(desiredDelta, 2f * Math.min(leftSlack, rightSlack));
                widths[p] = baseWidths[p] + delta;
                widths[p - 1] = baseWidths[p - 1] - delta * 0.5f;
                widths[p + 1] = baseWidths[p + 1] - delta * 0.5f;
            }
        }

        float cursor = isRtl ? box.maxX() : box.x();
        for (int i = 0; i < n; i++) {
            float w = widths[i];
            float x = isRtl ? cursor - w : cursor;
            itemRects[i] = new Rect(x, box.y(), w, height);
            cursor = isRtl ? x - gap : x + w + gap;
        }
        for (int i = n; i < itemRects.length; i++) {
            itemRects[i] = Rect.EMPTY;
        }
    }

    /// Computes target corner radii for visible item {@code index}.
    private CornerRadii targetRadii(int index, float height, boolean hasOverflowButton, boolean isRtl) {
        float pill = height * 0.5f;
        var tokens = tokens();
        if (variant == M3ButtonGroupVariant.STANDARD) {
            boolean pressed = index == pressedIndex && !isItemSelected(index);
            float r = (pressed && tokens.motion().expressive())
                    ? Math.min(pill, tokens.shapes().small())
                    : pill;
            return CornerRadii.all(r);
        }

        // Connected variant: outer corners pill, inner corners small (4dp at XS/S), selected morphs all to pill.
        boolean selected = isItemSelected(index);
        boolean pressed = index == pressedIndex && !selected;
        float innerRest = (size == ControlSize.XS || size == ControlSize.S)
                ? tokens.shapes().extraSmall()
                : tokens.shapes().small();
        float innerTarget = selected ? pill : (pressed ? tokens.shapes().extraSmall() : innerRest);
        boolean isFirst = index == 0;
        boolean isLast = index == visibleCount - 1 && !hasOverflowButton;
        float startR = isFirst ? pill : innerTarget;
        float endR = isLast ? pill : innerTarget;
        return isRtl
                ? new CornerRadii(endR, startR, startR, endR)
                : new CornerRadii(startR, endR, endR, startR);
    }

    /// Resolves animated corner radii for visible item {@code index}.
    private CornerRadii resolveRadii(int index, float height, boolean hasOverflowButton, boolean isRtl) {
        CornerRadii target = targetRadii(index, height, hasOverflowButton, isRtl);
        if (!canAnimateCorners()) {
            itemRadii[index] = target;
            return target;
        }
        var spec = tokens().motion().fastSpatial();
        boolean isFirst = index == 0;
        boolean isLast = index == visibleCount - 1 && !hasOverflowButton;
        float targetStart = isRtl ? target.topRight() : target.topLeft();
        float targetEnd = isRtl ? target.topLeft() : target.topRight();
        float innerTarget = isFirst ? targetEnd : targetStart;
        float outerTarget = isFirst ? targetStart : targetEnd;
        float inner = innerCornerSprings.get(index).animateTo(this, innerTarget, spec);
        float outer = outerCornerSprings.get(index).animateTo(this, outerTarget, spec);
        float startR = isFirst ? outer : inner;
        float endR = isLast ? outer : inner;
        CornerRadii resolved = isRtl
                ? new CornerRadii(endR, startR, startR, endR)
                : new CornerRadii(startR, endR, endR, startR);
        itemRadii[index] = resolved;
        return resolved;
    }

    /// Pointer, keyboard, and semantic interaction handler for {@link M3ButtonGroupWidget}.
    @NotNullByDefault
    static final class Behavior<K> implements ControlBehavior<M3ButtonGroupWidget<K>> {
        @Override
        public void pointer(M3ButtonGroupWidget<K> c, RoutedEventContext<PointerEvent> cx) {
            if (SkinDrawing.isEffectivelyDisabled(c)) return;
            var event = cx.event();
            @Nullable PartId part = cx.targetPartId();
            var dispatcher = c.runtime().inputDispatcher();
            if (event.action() == PointerAction.DOWN && event.button() <= 1 && part != null) {
                if (part == OVERFLOW_PART) {
                    if (c.isOverflowOpen()) c.closeOverflow(); else c.openOverflow();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                int idx = c.parts.indexOf(part);
                if (idx >= 0 && idx < c.visibleCount && !c.items.get(idx).disabled()) {
                    c.focusedIndex = idx;
                    c.runtime().focusManager().requestFocus(new FocusTarget(c, part), false);
                    c.capturedPointer = event.pointerId();
                    c.pressedIndex = idx;
                    c.activeExpansionIndex = idx;
                    dispatcher.setPointerCapture(event.pointerId(), c, null);
                    var press = new PressInteraction.Press(cx.localX(), cx.localY(), part, false);
                    c.activePresses.put(event.pointerId(), press);
                    c.interactionSource.emit(press);
                    c.markDirty(DirtyDomain.PAINT);
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            } else if (event.pointerId() == c.capturedPointer
                    && (event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL)) {
                dispatcher.releasePointerCapture(event.pointerId());
                int idx = c.pressedIndex;
                c.capturedPointer = -1;
                c.pressedIndex = -1;
                @Nullable var press = c.activePresses.remove(event.pointerId());
                if (press != null) {
                    c.interactionSource.emit(event.action() == PointerAction.UP
                            ? new PressInteraction.Release(press)
                            : new PressInteraction.Cancel(press));
                }
                if (event.action() == PointerAction.UP && idx >= 0 && idx < c.visibleCount
                        && c.itemRect(idx).contains(cx.localX(), cx.localY())) {
                    c.activateItem(idx);
                }
                c.markDirty(DirtyDomain.PAINT);
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        @Override
        public void key(M3ButtonGroupWidget<K> c, RoutedEventContext<KeyEvent> cx) {
            if (SkinDrawing.isEffectivelyDisabled(c)) return;
            var event = cx.event();
            @Nullable PartId part = cx.targetPartId();
            int idx = part == null ? c.focusedIndex : c.parts.indexOf(part);
            boolean isRtl = c.rtl();

            if (event.action() == KeyAction.UP) {
                if ((event.physicalKey() == PhysicalKey.SPACE || event.physicalKey() == PhysicalKey.ENTER)
                        && c.pressedIndex >= 0 && c.capturedPointer < 0) {
                    c.pressedIndex = -1;
                    c.markDirty(DirtyDomain.PAINT);
                }
                return;
            }
            if (event.action() != KeyAction.DOWN && event.action() != KeyAction.REPEAT) return;

            switch (event.physicalKey()) {
                case RIGHT -> c.moveFocus(idx, isRtl ? -1 : 1);
                case LEFT -> c.moveFocus(idx, isRtl ? 1 : -1);
                case HOME -> {
                    int first = c.firstEnabledIndex();
                    if (first >= 0) c.focusItem(first);
                }
                case END -> {
                    int last = c.lastEnabledIndex();
                    if (last >= 0) c.focusItem(last);
                }
                case SPACE, ENTER -> {
                    if (part == OVERFLOW_PART) {
                        if (c.isOverflowOpen()) c.closeOverflow(); else c.openOverflow();
                    } else if (idx >= 0 && idx < c.visibleCount && !c.items.get(idx).disabled()) {
                        c.pressedIndex = idx;
                        c.activeExpansionIndex = idx;
                        c.activateItem(idx);
                    } else {
                        return;
                    }
                }
                case ESCAPE -> {
                    if (c.isOverflowOpen()) c.closeOverflow();
                    else return;
                }
                default -> { return; }
            }
            cx.preventDefault();
            cx.stopPropagation();
        }

        @Override
        public boolean perform(M3ButtonGroupWidget<K> c, @Nullable PartId part,
                               SemanticAction action, @Nullable Object arg) {
            if (action != SemanticAction.CLICK || SkinDrawing.isEffectivelyDisabled(c) || part == null) {
                return false;
            }
            if (part == OVERFLOW_PART) {
                if (c.isOverflowOpen()) c.closeOverflow(); else c.openOverflow();
                return true;
            }
            int idx = c.parts.indexOf(part);
            if (idx < 0 || idx >= c.visibleCount || c.items.get(idx).disabled()) return false;
            c.activateItem(idx);
            return true;
        }
    }

    /// Measure, sub-part geometry, and rendering skin for {@link M3ButtonGroupWidget}.
    @NotNullByDefault
    static final class Skin<K> implements ControlSkin<M3ButtonGroupWidget<K>> {
        @Override
        public float intrinsic(M3ButtonGroupWidget<K> c, IntrinsicKind kind, float crossExtent) {
            float h = c.targetHeight();
            if (kind == IntrinsicKind.MIN_BLOCK || kind == IntrinsicKind.MAX_BLOCK) return h;
            c.ensureCaptions(h);
            int n = c.items.size();
            if (n == 0) return 0f;
            float gap = c.itemGap();
            float sum = 0f;
            for (int i = 0; i < n; i++) {
                sum += kind == IntrinsicKind.MIN_INLINE
                        ? Math.min(c.intrinsicItemWidth(i, h), MIN_ITEM_WIDTH)
                        : c.intrinsicItemWidth(i, h);
            }
            return sum + Math.max(0, n - 1) * gap;
        }

        @Override
        public LayoutMetrics measure(M3ButtonGroupWidget<K> c, LayoutContext cx, BoxConstraints limits) {
            float h = c.targetHeight();
            c.ensureCaptions(h);
            int n = c.items.size();
            float gap = c.itemGap();

            float[] naturals = new float[n];
            float totalNatural = 0f;
            for (int i = 0; i < n; i++) {
                naturals[i] = c.intrinsicItemWidth(i, h);
                totalNatural += naturals[i];
            }
            totalNatural += Math.max(0, n - 1) * gap;

            float maxW = limits.maxWidth();
            float chosenW = Float.isFinite(maxW) ? limits.constrain(new Size(totalNatural, h)).width() : totalNatural;
            if (c.baseWidths.length != n) c.baseWidths = new float[n];

            boolean showOverflow = false;
            int vis = n;
            float overflowW = h;
            if (c.overflowMenu && Float.isFinite(maxW) && n > 1) {
                float minTotal = 0f;
                for (int i = 0; i < n; i++) {
                    minTotal += Math.min(naturals[i], MIN_ITEM_WIDTH);
                }
                minTotal += (n - 1) * gap;
                if (minTotal > maxW) {
                    showOverflow = true;
                    float avail = Math.max(0f, maxW - overflowW - gap);
                    float acc = 0f;
                    vis = 0;
                    for (int i = 0; i < n; i++) {
                        float step = Math.min(naturals[i], MIN_ITEM_WIDTH) + (vis > 0 ? gap : 0f);
                        if (acc + step <= avail) {
                            acc += step;
                            vis++;
                        } else {
                            break;
                        }
                    }
                    if (vis == 0) vis = 1;
                }
            }
            c.visibleCount = vis;

            float itemsArea = showOverflow ? Math.max(0f, chosenW - overflowW - gap) : chosenW;
            float totalGaps = Math.max(0, vis - 1) * gap;
            float usable = Math.max(0f, itemsArea - totalGaps);

            float weightSum = 0f;
            float fixedSum = 0f;
            for (int i = 0; i < vis; i++) {
                float wt = c.items.get(i).weight();
                if (wt > 0f) weightSum += wt;
                else fixedSum += naturals[i];
            }

            if (weightSum > 0f && usable > fixedSum) {
                float flexSpace = usable - fixedSum;
                for (int i = 0; i < vis; i++) {
                    float wt = c.items.get(i).weight();
                    c.baseWidths[i] = wt > 0f ? flexSpace * (wt / weightSum) : naturals[i];
                }
            } else {
                float sumVis = 0f;
                for (int i = 0; i < vis; i++) sumVis += naturals[i];
                float ratio = sumVis > 0f && usable > 0f ? usable / sumVis : 1f;
                for (int i = 0; i < vis; i++) {
                    c.baseWidths[i] = naturals[i] * ratio;
                }
            }
            for (int i = vis; i < n; i++) c.baseWidths[i] = 0f;

            var resolved = limits.constrain(new Size(chosenW, h));
            float groupW = showOverflow ? Math.max(0f, resolved.width() - overflowW - gap) : resolved.width();
            var groupBox = c.rtl() && showOverflow
                    ? new Rect(overflowW + gap, 0f, groupW, resolved.height())
                    : new Rect(0f, 0f, groupW, resolved.height());
            c.overflowRect = showOverflow
                    ? new Rect(c.rtl() ? 0f : resolved.width() - overflowW, 0f, overflowW, resolved.height())
                    : Rect.EMPTY;
            c.computeItemRects(groupBox, 0f);

            if (c.overflowOverlay != null) {
                var overlayMetrics = cx.layout(c.overflowOverlay,
                        BoxConstraints.loose(new Size(Math.max(160f, resolved.width()), 320f)), false);
                float ox = c.overflowRect.isEmpty() ? 0f
                        : Math.max(0f, c.overflowRect.maxX() - overlayMetrics.width());
                cx.place(c.overflowOverlay, ox, resolved.height() + 4f);
            }
            return LayoutMetrics.of(resolved.width(), resolved.height());
        }

        @Override
        public @Unmodifiable List<SubPart> subParts(M3ButtonGroupWidget<K> c, Rect box) {
            if (box.isEmpty()) return List.of();
            boolean disabledAll = SkinDrawing.isEffectivelyDisabled(c);
            var list = new ArrayList<SubPart>(c.visibleCount + (c.overflowRect.isEmpty() ? 0 : 1));
            SemanticRole itemRole = c.selectionMode == M3ButtonGroupSelectionMode.SINGLE
                    ? SemanticRole.RADIO
                    : SemanticRole.BUTTON;
            for (int i = 0; i < c.visibleCount; i++) {
                var item = c.items.get(i);
                var rect = c.itemRects[i];
                if (rect.isEmpty()) continue;
                String name = item.label().isEmpty() && item.tooltip() != null ? item.tooltip() : item.label();
                list.add(new SubPart(c.parts.get(i), rect, !disabledAll && !item.disabled(),
                        false, itemRole, name, null, null, null));
            }
            if (!c.overflowRect.isEmpty()) {
                list.add(new SubPart(OVERFLOW_PART, c.overflowRect, !disabledAll,
                        false, SemanticRole.BUTTON, "More options", null, null, null));
            }
            return List.copyOf(list);
        }

        @Override
        public void paint(M3ButtonGroupWidget<K> c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var tokens = c.tokens();
            var colors = tokens.colors();
            boolean disabledAll = SkinDrawing.isEffectivelyDisabled(c);
            boolean isRtl = c.rtl();
            boolean hasOverflow = !c.overflowRect.isEmpty();
            float height = box.height();
            float gap = c.itemGap();

            float expansion = 0f;
            if (c.canAnimateExpansion()) {
                float target = c.pressedIndex >= 0 ? 1f : 0f;
                expansion = c.expansionDriver.animateTo(c, target, tokens.motion().fastSpatial());
                if (c.pressedIndex < 0 && expansion <= 0.001f) {
                    c.activeExpansionIndex = -1;
                    expansion = 0f;
                }
            } else {
                expansion = 0f;
                if (c.pressedIndex < 0) c.activeExpansionIndex = -1;
            }

            Rect localGroupBox = isRtl && hasOverflow
                    ? new Rect(c.overflowRect.width() + gap, 0f,
                            Math.max(0f, box.width() - c.overflowRect.width() - gap), height)
                    : new Rect(0f, 0f,
                            hasOverflow ? Math.max(0f, box.width() - c.overflowRect.width() - gap) : box.width(), height);
            c.computeItemRects(localGroupBox, expansion);

            float disabledContainerAlpha = tokens.motion().expressive()
                    ? M3StateLayer.EXPRESSIVE_DISABLED_CONTAINER_ALPHA
                    : M3StateLayer.DISABLED_CONTAINER_ALPHA;

            for (int i = 0; i < c.visibleCount; i++) {
                var item = c.items.get(i);
                var localRect = c.itemRects[i];
                if (localRect.isEmpty()) continue;
                var rect = new Rect(box.x() + localRect.x(), box.y() + localRect.y(),
                        localRect.width(), localRect.height());
                var part = c.parts.get(i);
                boolean disabled = disabledAll || item.disabled();
                boolean selected = c.isItemSelected(i);
                int mask = c.partPseudoStateMask(part);
                boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
                boolean focused = !disabled && (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;
                boolean pressed = !disabled && (i == c.pressedIndex || (mask & PseudoState.PRESSED.mask()) != 0);

                CornerRadii radii = c.resolveRadii(i, height, hasOverflow, isRtl);
                var shape = RoundedRect.of(rect, radii);

                Color container;
                Color ink;
                if (disabled) {
                    container = (c.controlStyle == ControlStyle.FILL || c.controlStyle == ControlStyle.QUIET || selected)
                            ? withAlpha(colors.onSurface(), disabledContainerAlpha)
                            : Color.TRANSPARENT;
                    ink = withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
                } else if (selected) {
                    if (c.variant == M3ButtonGroupVariant.CONNECTED) {
                        container = c.controlStyle == ControlStyle.FILL ? colors.primary() : colors.secondaryContainer();
                        ink = c.controlStyle == ControlStyle.FILL ? colors.onPrimary() : colors.onSecondaryContainer();
                    } else {
                        container = colors.primary();
                        ink = colors.onPrimary();
                    }
                } else if (c.controlStyle == ControlStyle.FILL) {
                    container = c.variant == M3ButtonGroupVariant.CONNECTED
                            ? colors.surfaceContainerHighest()
                            : colors.secondaryContainer();
                    ink = c.variant == M3ButtonGroupVariant.CONNECTED
                            ? colors.onSurfaceVariant()
                            : colors.onSecondaryContainer();
                } else if (c.controlStyle == ControlStyle.QUIET) {
                    container = colors.secondaryContainer();
                    ink = colors.onSecondaryContainer();
                } else {
                    container = Color.TRANSPARENT;
                    ink = colors.onSurfaceVariant();
                }

                if (container.alpha() > 0f) {
                    canvas.fillRoundedRect(shape, Brush.solid(container));
                }
                if (c.controlStyle == ControlStyle.OUTLINE && !selected) {
                    Color edge = disabled ? withAlpha(colors.onSurface(), disabledContainerAlpha)
                            : tokens.motion().expressive() ? colors.outlineVariant() : colors.outline();
                    canvas.strokeRoundedRect(shape, 1f, Brush.solid(edge));
                }
                if (!disabled && c.indication != null) {
                    c.indication.paintLayer(canvas, box, shape, ink, ink, hovered, focused, pressed, false, part, tokens);
                }

                @Nullable StandardIcon icon = selected
                        ? (item.selectedIcon() != null ? item.selectedIcon()
                                : (c.showSelectedCheckmark ? StandardIcon.CHECK : item.icon()))
                        : item.icon();
                @Nullable var caption = c.captions[i];
                float iconEdge = height >= 56f ? 24f : 18f;
                SkinDrawing.content(c, canvas, rect, caption, icon, null, iconEdge, ICON_GAP, 1.8f, ink);
                SkinDrawing.outerFocusRing(c, canvas, box, rect, radii, part, 3f, 2f, colors.secondary());
            }

            if (hasOverflow) {
                var oRect = new Rect(box.x() + c.overflowRect.x(), box.y() + c.overflowRect.y(),
                        c.overflowRect.width(), c.overflowRect.height());
                float pill = height * 0.5f;
                float inner = (c.size == ControlSize.XS || c.size == ControlSize.S)
                        ? tokens.shapes().extraSmall()
                        : tokens.shapes().small();
                CornerRadii oRadii = c.variant == M3ButtonGroupVariant.CONNECTED
                        ? (isRtl ? new CornerRadii(pill, inner, inner, pill) : new CornerRadii(inner, pill, pill, inner))
                        : CornerRadii.all(pill);
                var oShape = RoundedRect.of(oRect, oRadii);
                Color bg = disabledAll ? withAlpha(colors.onSurface(), disabledContainerAlpha)
                        : (c.controlStyle == ControlStyle.OUTLINE ? Color.TRANSPARENT : colors.secondaryContainer());
                Color ink = disabledAll ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                        : colors.onSecondaryContainer();
                if (bg.alpha() > 0f) canvas.fillRoundedRect(oShape, Brush.solid(bg));
                if (c.controlStyle == ControlStyle.OUTLINE) {
                    canvas.strokeRoundedRect(oShape, 1f, Brush.solid(colors.outline()));
                }
                float cx = oRect.centerX();
                float cy = oRect.centerY();
                Brush dotBrush = Brush.solid(ink);
                canvas.fillCircle(cx - 5f, cy, 1.6f, dotBrush);
                canvas.fillCircle(cx, cy, 1.6f, dotBrush);
                canvas.fillCircle(cx + 5f, cy, 1.6f, dotBrush);
                SkinDrawing.outerFocusRing(c, canvas, box, oRect, oRadii, OVERFLOW_PART, 3f, 2f, colors.secondary());
            }
        }
    }
}
