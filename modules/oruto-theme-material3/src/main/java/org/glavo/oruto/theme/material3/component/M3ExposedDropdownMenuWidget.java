package org.glavo.oruto.theme.material3.component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.M3MenuStyle;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.M3Styles;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.AnchoredOverlayLayout;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Material Design 3 Exposed Dropdown Menu composing {@link M3TextFieldWidget} with an anchored,
/// viewport-flipping MD3 menu supporting both read-only selection and live-filtered editable modes.
@NotNullByDefault
public final class M3ExposedDropdownMenuWidget<T> extends ContainerWidget implements OverlayPainter {
    /// Gap in dp between the trigger field and the anchored menu popup.
    private static final float POPUP_GAP = 4f;
    /// Gap in dp between separate group cards when grouped rendering is enabled.
    private static final float GROUP_GAP = 4f;
    /// Vertical padding in dp inside each menu card.
    private static final float CARD_PAD_Y = 4f;

    /// Field visual variant (`OUTLINED` or `FILLED`).
    private final M3TextFieldVariant variant;
    /// Full immutable option catalog.
    private final @Unmodifiable List<T> items;
    /// Label projection for each option.
    private final Function<T, String> labelFn;
    /// Controlled selected value signal.
    private final ReadableSignal<@Nullable T> selected;
    /// Callback invoked when the user selects or clears a value.
    private final Consumer<@Nullable T> onSelect;
    /// Whether the user may type to filter options live.
    private final boolean editable;
    /// Composed Material 3 text field trigger.
    private final M3TextFieldWidget field;
    /// Anchored popup overlay child mounted while open.
    private final PopupSurface popupSurface;
    /// Reactive open state signal.
    private final BooleanSignal open = Signal.ofBoolean(false);
    /// Active rotating chevron angle (`0` closed, `1` open = `180deg`).
    private final SpringDriver chevronAngle = Material3MotionScheme.springDriver();
    /// Live filter query text (empty when showing full list).
    private String query = "";
    /// Flag suppressing draft filter updates while syncing committed selection text.
    private boolean syncingText;
    /// Highlighted index inside {@link #filteredItems}.
    private int highlightedIndex = -1;
    /// Current filtered options snapshot.
    private List<T> filteredItems = new ArrayList<>();
    /// Optional custom live filter predicate.
    private @Nullable BiPredicate<T, String> filterPredicate;
    /// Optional group key extractor used to split grouped menu cards.
    private @Nullable Function<T, @Nullable String> groupKeyFn;
    /// Optional explicit menu style override (falls back to {@link M3Styles#menuStyle(Widget)}).
    private @Nullable M3MenuStyle explicitMenuStyle;
    /// Optional explicit grouped toggle override (falls back to {@link M3Styles#menuGrouped(Widget)}).
    private @Nullable Boolean explicitMenuGrouped;
    /// Empty filter state message.
    private String emptyText = "No matching options";
    /// Maximum popup height in dp before scrolling.
    private float maxDropdownHeight = 280f;
    /// Anchor world Y recorded when opened so ancestor scroll dismisses cleanly.
    private float openAnchorY = Float.NaN;
    /// Whether the most recent placement flipped above the trigger field.
    private boolean flippedAbove;
    /// Last popup bounds relative to this widget for hit-testing and inspection.
    private Rect popupBounds = Rect.EMPTY;
    /// Cached trigger width passed to the popup overlay.
    private float triggerWidth = 280f;
    /// Cached trigger box height (excluding supporting text).
    private float triggerFieldBottom = 56f;

    /// Constructs a Material 3 exposed dropdown menu.
    public M3ExposedDropdownMenuWidget(M3TextFieldVariant variant, String label,
                                       List<T> items, Function<T, String> labelFn,
                                       ReadableSignal<@Nullable T> selected,
                                       Consumer<@Nullable T> onSelect, boolean editable) {
        this(variant, label, items, labelFn, selected, onSelect, editable, false);
    }

    /// Constructs a Material 3 exposed dropdown menu with optional clear button configured before parenting.
    M3ExposedDropdownMenuWidget(M3TextFieldVariant variant, String label,
                                List<T> items, Function<T, String> labelFn,
                                ReadableSignal<@Nullable T> selected,
                                Consumer<@Nullable T> onSelect, boolean editable, boolean clearable) {
        this.variant = Objects.requireNonNull(variant, "variant");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.labelFn = Objects.requireNonNull(labelFn, "labelFn");
        this.selected = Objects.requireNonNull(selected, "selected");
        this.onSelect = Objects.requireNonNull(onSelect, "onSelect");
        this.editable = editable;
        this.field = M3TextFieldWidget.of(variant, Objects.requireNonNull(label, "label"));
        if (clearable) {
            this.field.clearable();
        }
        this.popupSurface = new PopupSurface();
        this.field.input().semanticRole(SemanticRole.COMBO_BOX);
        if (!editable) {
            this.field.input().readOnly(true);
        }
        rebuildFiltered("");
        syncFieldTextFromSelection();
        installHandlers();
        children(field, popupSurface);
        whenActive(scope -> scope.onDispose(() -> dismiss(false)));
    }

    /// Creates a non-editable exposed dropdown menu.
    public static <T> M3ExposedDropdownMenuWidget<T> of(
            M3TextFieldVariant variant, String label,
            List<T> items, Function<T, String> labelFn,
            ReadableSignal<@Nullable T> selected, Consumer<@Nullable T> onSelect) {
        return new M3ExposedDropdownMenuWidget<>(variant, label, items, labelFn, selected, onSelect, false);
    }

    /// Creates an editable / live-filterable exposed dropdown menu.
    public static <T> M3ExposedDropdownMenuWidget<T> editable(
            M3TextFieldVariant variant, String label,
            List<T> items, Function<T, String> labelFn,
            ReadableSignal<@Nullable T> selected, Consumer<@Nullable T> onSelect) {
        return new M3ExposedDropdownMenuWidget<>(variant, label, items, labelFn, selected, onSelect, true);
    }

    /// Sets the leading icon on the composed text field.
    public M3ExposedDropdownMenuWidget<T> leadingIcon(StandardIcon icon) {
        field.leadingIcon(icon);
        return this;
    }

    /// Sets inline prefix text shown when the floating label is elevated.
    public M3ExposedDropdownMenuWidget<T> prefixText(@Nullable String text) {
        field.prefixText(text);
        return this;
    }

    /// Sets inline suffix text shown when the floating label is elevated.
    public M3ExposedDropdownMenuWidget<T> suffixText(@Nullable String text) {
        field.suffixText(text);
        return this;
    }

    /// Sets helper supporting text beneath the field.
    public M3ExposedDropdownMenuWidget<T> supportingText(String text) {
        field.supportingText(text);
        return this;
    }

    /// Binds a reactive validation error signal beneath the field.
    public M3ExposedDropdownMenuWidget<T> errorText(ReadableSignal<@Nullable String> signal) {
        field.errorText(signal);
        return this;
    }

    /// Enables a trailing clear button (primarily for editable menus) before mount.
    public M3ExposedDropdownMenuWidget<T> clearable(boolean enabled) {
        checkBeforeMount();
        if (enabled && field.parent() == null) {
            field.clearable();
        }
        return this;
    }

    /// Sets a custom live filtering predicate for editable mode.
    public M3ExposedDropdownMenuWidget<T> filter(@Nullable BiPredicate<T, String> predicate) {
        checkMutation();
        this.filterPredicate = predicate;
        if (editable) rebuildFiltered(query);
        return this;
    }

    /// Sets the empty filter caption (default `"No matching options"`).
    public M3ExposedDropdownMenuWidget<T> emptyText(String text) {
        checkMutation();
        this.emptyText = Objects.requireNonNull(text, "text");
        return this;
    }

    /// Sets the maximum popup height in logical dp before vertical scrolling engages.
    public M3ExposedDropdownMenuWidget<T> maxDropdownHeight(float dp) {
        checkMutation();
        if (!Float.isFinite(dp) || dp <= 0f) {
            throw new IllegalArgumentException("maxDropdownHeight must be positive and finite: " + dp);
        }
        this.maxDropdownHeight = dp;
        return this;
    }

    /// Sets an explicit menu color style (`STANDARD` or `VIBRANT`).
    public M3ExposedDropdownMenuWidget<T> menuStyle(M3MenuStyle style) {
        checkMutation();
        this.explicitMenuStyle = Objects.requireNonNull(style, "style");
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Enables or disables grouped rounded card rendering partitioned by {@link #groupKey(Function)}.
    public M3ExposedDropdownMenuWidget<T> menuGrouped(boolean grouped) {
        checkMutation();
        this.explicitMenuGrouped = grouped;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Supplies a group key extractor used to split grouped menu cards whenever the key changes.
    public M3ExposedDropdownMenuWidget<T> groupKey(@Nullable Function<T, @Nullable String> extractor) {
        checkMutation();
        this.groupKeyFn = extractor;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the composed {@link M3TextFieldWidget} trigger.
    public M3TextFieldWidget field() {
        return field;
    }

    /// Reports whether the dropdown menu is currently open.
    public boolean isOpen() {
        return open.peek();
    }

    /// Reports whether this dropdown supports live typing and filtering.
    public boolean isEditable() {
        return editable;
    }

    /// Returns the currently highlighted option index in {@link #filteredItems()}, or `-1`.
    public int highlightedIndex() {
        return highlightedIndex;
    }

    /// Returns the currently visible filtered options snapshot.
    public @Unmodifiable List<T> filteredItems() {
        return List.copyOf(filteredItems);
    }

    /// Returns whether the last popup placement flipped above the trigger field.
    public boolean isFlippedAbove() {
        return flippedAbove;
    }

    /// Returns the resolved effective menu style.
    public M3MenuStyle effectiveMenuStyle() {
        return explicitMenuStyle != null ? explicitMenuStyle : M3Styles.menuStyle(this);
    }

    /// Returns whether grouped card rendering is currently active.
    public boolean effectiveMenuGrouped() {
        return explicitMenuGrouped != null ? explicitMenuGrouped : M3Styles.menuGrouped(this);
    }

    /// Returns the empty-state message shown when filtering matches zero options.
    public String emptyText() {
        return emptyText;
    }

    /// Opens the dropdown menu when mounted and enabled.
    public void openMenu() {
        checkMutation();
        if (open.peek() || !isMounted() || SkinDrawing.isEffectivelyDisabled(this)) return;
        if (editable) {
            rebuildFiltered(query);
        } else {
            rebuildFiltered("");
        }
        int selIdx = indexOfSelected(filteredItems);
        highlightedIndex = selIdx >= 0 ? selIdx : (filteredItems.isEmpty() ? -1 : 0);
        popupSurface.scrollY = 0d;
        var ac = AnchoredOverlayLayout.resolveAnchorAndClip(this, runtime().lastHitTestSnapshot(),
                triggerWidth, triggerFieldBottom);
        openAnchorY = ac.anchor().y();
        open.set(true);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
    }

    /// Closes the dropdown menu and optionally restores focus to the trigger field.
    public void closeMenu() {
        dismiss(true);
    }

    /// Closes the dropdown menu without modifying selection.
    private void dismiss(boolean restoreFocus) {
        if (!open.peek()) return;
        open.set(false);
        highlightedIndex = -1;
        openAnchorY = Float.NaN;
        popupBounds = Rect.EMPTY;
        if (editable) {
            query = "";
            syncFieldTextFromSelection();
        }
        if (restoreFocus && isMounted() && !SkinDrawing.isEffectivelyDisabled(this)) {
            focusManager().requestFocus(new FocusTarget(field.input(), null), FocusOrigin.PROGRAMMATIC, false);
        }
        if (isMounted()) {
            var phase = runtime().currentPhase();
            if (phase == org.glavo.oruto.core.CommitPhase.IDLE
                    || phase == org.glavo.oruto.core.CommitPhase.EVENT_BATCH
                    || phase == org.glavo.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
                markDirty(DirtyDomain.LAYOUT);
                markDirty(DirtyDomain.PAINT);
                markDirty(DirtyDomain.SEMANTICS);
            } else {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    markDirty(DirtyDomain.LAYOUT);
                    markDirty(DirtyDomain.PAINT);
                    markDirty(DirtyDomain.SEMANTICS);
                });
            }
        }
    }

    /// Commits {@code option} and closes the popup, restoring focus to the trigger input.
    private void selectOption(T option) {
        if (SkinDrawing.isEffectivelyDisabled(this)) return;
        query = "";
        onSelect.accept(option);
        syncFieldTextFromSelection();
        dismiss(true);
    }

    /// Rebuilds {@link #filteredItems} for {@code filterQuery}.
    private void rebuildFiltered(String filterQuery) {
        filteredItems = new ArrayList<>();
        if (!editable || filterQuery.isEmpty()) {
            filteredItems.addAll(items);
        } else if (filterPredicate != null) {
            for (T item : items) {
                if (filterPredicate.test(item, filterQuery)) filteredItems.add(item);
            }
        } else {
            String lower = filterQuery.toLowerCase(Locale.ROOT);
            for (T item : items) {
                if (labelFn.apply(item).toLowerCase(Locale.ROOT).contains(lower)) {
                    filteredItems.add(item);
                }
            }
        }
        if (filteredItems.isEmpty()) {
            highlightedIndex = -1;
        } else if (highlightedIndex < 0 || highlightedIndex >= filteredItems.size()) {
            highlightedIndex = 0;
        }
    }

    /// Finds the index of the currently selected value in {@code list}, or `-1`.
    private int indexOfSelected(List<T> list) {
        @Nullable T current = selected.peek();
        if (current == null) return -1;
        for (int i = 0; i < list.size(); i++) {
            if (Objects.equals(list.get(i), current)) return i;
        }
        return -1;
    }

    /// Mirrors the controlled selection label into the composed text field input.
    private void syncFieldTextFromSelection() {
        @Nullable T value = selected.peek();
        String display = value == null ? "" : labelFn.apply(value);
        if (display.equals(field.input().text())) return;
        syncingText = true;
        boolean wasReadOnly = field.input().isReadOnly();
        try {
            if (wasReadOnly) field.input().readOnly(false);
            field.input().requestText(display);
        } finally {
            if (wasReadOnly) field.input().readOnly(true);
            syncingText = false;
        }
    }

    /// Attaches pointer, keyboard, focus, and live-filter handlers.
    private void installHandlers() {
        onPointer(EventPhase.CAPTURING, cx -> {
            if (SkinDrawing.isEffectivelyDisabled(this)) return;
            if (cx.event().action() != PointerAction.DOWN || cx.event().button() > 1) return;
            if (cx.target() == popupSurface) return;
            if (cx.localY() <= triggerFieldBottom) {
                focusManager().requestFocus(new FocusTarget(field.input(), null), FocusOrigin.POINTER, false);
                if (!editable) {
                    if (open.peek()) dismiss(false);
                    else openMenu();
                    cx.preventDefault();
                    cx.stopPropagation();
                } else if (!open.peek()) {
                    openMenu();
                }
            }
        });
        onKey(EventPhase.CAPTURING, this::handleKey);
        onFocusOut(event -> {
            @Nullable var next = event.relatedTarget();
            for (@Nullable Widget node = next == null ? null : next.widget(); node != null; node = node.parent()) {
                if (node == this) return;
            }
            if (open.peek()) dismiss(false);
        });
    }

    /// Processes keyboard menu opening, Up/Down highlight navigation, Enter commit, and Escape cancel.
    private void handleKey(RoutedEventContext<KeyEvent> cx) {
        if (SkinDrawing.isEffectivelyDisabled(this)) return;
        var ev = cx.event();
        if (ev.action() == KeyAction.UP) return;
        PhysicalKey key = ev.physicalKey();
        if (!open.peek()) {
            if (key == PhysicalKey.DOWN || key == PhysicalKey.UP
                    || (!editable && (key == PhysicalKey.SPACE || key == PhysicalKey.ENTER))) {
                openMenu();
                cx.preventDefault();
                cx.stopPropagation();
            }
            return;
        }
        switch (key) {
            case ESCAPE -> {
                dismiss(true);
                cx.preventDefault();
                cx.stopPropagation();
            }
            case DOWN -> {
                if (!filteredItems.isEmpty()) {
                    highlightedIndex = Math.floorMod(highlightedIndex + 1, filteredItems.size());
                    popupSurface.ensureHighlightedVisible();
                    markDirty(DirtyDomain.PAINT);
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case UP -> {
                if (!filteredItems.isEmpty()) {
                    highlightedIndex = Math.floorMod(highlightedIndex - 1, filteredItems.size());
                    popupSurface.ensureHighlightedVisible();
                    markDirty(DirtyDomain.PAINT);
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case ENTER -> {
                if (highlightedIndex >= 0 && highlightedIndex < filteredItems.size()) {
                    selectOption(filteredItems.get(highlightedIndex));
                } else {
                    dismiss(true);
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
            case SPACE -> {
                if (!editable) {
                    if (highlightedIndex >= 0 && highlightedIndex < filteredItems.size()) {
                        selectOption(filteredItems.get(highlightedIndex));
                    } else {
                        dismiss(true);
                    }
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            }
            default -> {}
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
        watchPaint(() -> {
            @Nullable T val = selected.get();
            if (!editable || !open.peek()) {
                syncFieldTextFromSelection();
            }
            if (editable && field.input().textSignal().get().isEmpty() && val != null && !open.peek()) {
                // Allow external clearing without trapping stale values.
            }
        });
        if (editable) {
            mountScope().effect(() -> {
                String current = field.input().textSignal().get();
                if (syncingText) return;
                if (current.isEmpty() && !open.peek()) {
                    query = "";
                    rebuildFiltered("");
                    return;
                }
                if (current.equals(query) && !open.peek()) return;
                query = current;
                rebuildFiltered(query);
                var guard = mountGuard();
                boolean shouldOpen = !current.isEmpty()
                        && isMounted() && !SkinDrawing.isEffectivelyDisabled(this)
                        && (field.input().pseudoStateMask() & org.glavo.oruto.core.style.PseudoState.FOCUSED.mask()) != 0
                        && !open.peek();
                var phase = runtime().currentPhase();
                if (phase == org.glavo.oruto.core.CommitPhase.IDLE
                        || phase == org.glavo.oruto.core.CommitPhase.EVENT_BATCH
                        || phase == org.glavo.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
                    if (shouldOpen) open.set(true);
                    markDirty(DirtyDomain.LAYOUT);
                    markDirty(DirtyDomain.PAINT);
                } else {
                    runtime().scheduleAfterCommit(() -> {
                        if (!guard.isAlive()) return;
                        if (shouldOpen && !open.peek()) open.set(true);
                        markDirty(DirtyDomain.LAYOUT);
                        markDirty(DirtyDomain.PAINT);
                    });
                }
            });
        }
        mountScope().effect(() -> {
            if (SkinDrawing.isEffectivelyDisabled(this) && open.peek()) {
                var guard = mountGuard();
                var phase = runtime().currentPhase();
                if (phase == org.glavo.oruto.core.CommitPhase.IDLE
                        || phase == org.glavo.oruto.core.CommitPhase.EVENT_BATCH
                        || phase == org.glavo.oruto.core.CommitPhase.POST_COMMIT_EFFECTS) {
                    dismiss(false);
                } else {
                    runtime().scheduleAfterCommit(() -> {
                        if (guard.isAlive() && open.peek()) dismiss(false);
                    });
                }
            }
        });
    }

    @Override
    public boolean isOverlay() {
        return open.peek();
    }

    @Override
    public void onOutsidePress() {
        if (open.peek()) dismiss(false);
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.COMBO_BOX;
    }

    @Override
    public int semanticFlags(@Nullable org.glavo.oruto.core.control.PartId part) {
        return open.peek() ? SemanticFlag.EXPANDED.mask() : 0;
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var fm = cx.layout(field, limits, false);
        cx.place(field, 0f, 0f);
        triggerWidth = fm.width();
        float topOffset = variant == M3TextFieldVariant.OUTLINED ? 8f : 0f;
        triggerFieldBottom = topOffset + 56f;

        if (!open.peek()) {
            popupBounds = Rect.EMPTY;
            cx.layout(popupSurface, BoxConstraints.tight(Size.ZERO), false);
            cx.place(popupSurface, 0f, 0f);
            return fm;
        }

        float naturalH = popupSurface.measureTotalHeight();
        float desiredH = Math.min(maxDropdownHeight, naturalH);
        cx.layout(popupSurface, BoxConstraints.tight(new Size(triggerWidth, desiredH)), false);

        var snapshot = runtime().lastHitTestSnapshot();
        var ac = AnchoredOverlayLayout.resolveAnchorAndClip(this, snapshot, triggerWidth, triggerFieldBottom);
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        var pos = AnchoredOverlayLayout.placeRelative(
                ac.anchor(), ac.clip(), triggerWidth, desiredH,
                PopoverPlacement.BOTTOM_START, cx.writingMode(), rtl, POPUP_GAP, 4f);
        flippedAbove = pos.flippedAbove();
        float py = pos.flippedAbove() ? -desiredH - POPUP_GAP : triggerFieldBottom + POPUP_GAP;
        cx.place(popupSurface, pos.x(), py);
        popupBounds = new Rect(pos.x(), py, triggerWidth, desiredH);
        return fm;
    }

    /// Returns the last resolved popup bounds in local coordinates (empty when closed).
    public Rect popupBounds() {
        return popupBounds;
    }

    /// Paints the smoothly rotating trailing chevron (`0deg <-> 180deg`) over the trigger field slot.
    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (triggerWidth <= 0f) return;
        // Detect ancestor scrolling while open and dismiss cleanly.
        if (open.peek() && isMounted() && Float.isFinite(openAnchorY)) {
            var ac = AnchoredOverlayLayout.resolveAnchorAndClip(this, runtime().lastHitTestSnapshot(),
                    triggerWidth, triggerFieldBottom);
            if (Math.abs(ac.anchor().y() - openAnchorY) > 1f) {
                var guard = mountGuard();
                runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive() && open.peek()) dismiss(false);
                });
            }
        }
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        boolean disabled = SkinDrawing.isEffectivelyDisabled(this);
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float topOffset = variant == M3TextFieldVariant.OUTLINED ? 8f : 0f;
        float t = Math.clamp(chevronAngle.animateTo(this, open.peek() ? 1f : 0f, tokens.motion().fastSpatial()), 0f, 1f);
        float angleRad = t * (float) Math.PI;
        float cx = rtl ? 24f : triggerWidth - 24f;
        float cy = topOffset + 28f;
        Color ink = disabled
                ? M3StateLayer.overlayColor(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSurfaceVariant();
        var transform = Affine.translate(cx, cy).multiply(Affine.rotate(angleRad));
        canvas.withTransform(transform, rotated ->
                VectorIcons.paint(rotated, StandardIcon.CHEVRON_DOWN, new Rect(-12f, -12f, 24f, 24f), ink, 1.8f));
    }

    /// Anchored menu popup surface painting standard, vibrant, and grouped rounded cards.
    @NotNullByDefault
    private final class PopupSurface extends Widget implements OverlayPainter {
        /// Vertical scroll offset inside overflowing menus.
        double scrollY;
        /// Cached item row top positions computed for hit-testing and scrolling.
        private float[] rowTops = new float[0];
        /// Cached item group indices parallel to {@link #filteredItems}.
        private int[] rowGroups = new int[0];
        /// Cached group card top and bottom boundaries.
        private final List<float[]> groupCards = new ArrayList<>();

        PopupSurface() {
            focusable(false);
            hitTestPolicy(HitTestPolicy.OPAQUE);
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
        }

        private float rowHeight(Material3Tokens tokens) {
            return tokens.motion().expressive() ? 44f : 48f;
        }

        /// Computes row offsets, group card bounds, and total menu height.
        float measureTotalHeight() {
            var tokens = Material3Tokens.from(environment());
            float rh = rowHeight(tokens);
            boolean grouped = effectiveMenuGrouped() && groupKeyFn != null;
            groupCards.clear();
            if (filteredItems.isEmpty()) {
                rowTops = new float[0];
                rowGroups = new int[0];
                groupCards.add(new float[]{0f, CARD_PAD_Y * 2f + rh});
                return CARD_PAD_Y * 2f + rh;
            }
            rowTops = new float[filteredItems.size()];
            rowGroups = new int[filteredItems.size()];
            float y = 0f;
            int groupIndex = 0;
            @Nullable String prevKey = null;
            float cardStart = 0f;
            for (int i = 0; i < filteredItems.size(); i++) {
                @Nullable String key = grouped ? groupKeyFn.apply(filteredItems.get(i)) : null;
                boolean newGroup = i > 0 && grouped && !Objects.equals(prevKey, key);
                if (newGroup) {
                    y += CARD_PAD_Y;
                    groupCards.add(new float[]{cardStart, y});
                    y += GROUP_GAP;
                    cardStart = y;
                    y += CARD_PAD_Y;
                    groupIndex++;
                } else if (i == 0) {
                    y += CARD_PAD_Y;
                }
                rowTops[i] = y;
                rowGroups[i] = groupIndex;
                y += rh;
                prevKey = key;
            }
            y += CARD_PAD_Y;
            groupCards.add(new float[]{cardStart, y});
            return y;
        }

        /// Scrolls just enough to keep {@link #highlightedIndex} visible.
        void ensureHighlightedVisible() {
            if (highlightedIndex < 0 || highlightedIndex >= rowTops.length) return;
            var tokens = Material3Tokens.from(environment());
            float rh = rowHeight(tokens);
            float viewH = popupBounds.height();
            float total = measureTotalHeight();
            float maxScroll = Math.max(0f, total - viewH);
            float top = rowTops[highlightedIndex];
            float bottom = top + rh;
            if (top < scrollY) scrollY = top;
            else if (bottom > scrollY + viewH) scrollY = bottom - viewH;
            scrollY = Math.clamp(scrollY, 0d, maxScroll);
        }

        private int hitTestRow(float localY) {
            var tokens = Material3Tokens.from(environment());
            float rh = rowHeight(tokens);
            float y = localY + (float) scrollY;
            for (int i = 0; i < rowTops.length; i++) {
                if (y >= rowTops[i] && y < rowTops[i] + rh) return i;
            }
            return -1;
        }

        private void handlePointer(RoutedEventContext<PointerEvent> cx) {
            if (!open.peek()) return;
            if (cx.event().action() == PointerAction.SCROLL) {
                handleScroll(cx);
                return;
            }
            int idx = hitTestRow(cx.localY());
            if (cx.event().action() == PointerAction.MOVE) {
                if (idx >= 0 && idx != highlightedIndex) {
                    highlightedIndex = idx;
                    markDirty(DirtyDomain.PAINT);
                }
                return;
            }
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                if (idx >= 0 && idx < filteredItems.size()) {
                    selectOption(filteredItems.get(idx));
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        private void handleScroll(RoutedEventContext<PointerEvent> cx) {
            if (!open.peek()) return;
            float total = measureTotalHeight();
            float maxScroll = Math.max(0f, total - popupBounds.height());
            if (maxScroll <= 0f) return;
            double next = Math.clamp(scrollY + cx.event().scrollDeltaY(), 0d, maxScroll);
            if (Double.compare(next, scrollY) != 0) {
                scrollY = next;
                markDirty(DirtyDomain.PAINT);
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        private @Nullable TextLayoutResult shapeLabel(String text, float fontSize) {
            if (text.isEmpty() || !environment().containsLocal(TextWidget.FONTS)) return null;
            var env = environment();
            var fonts = env.get(TextWidget.FONTS);
            long rev = env.containsLocal(Environment.FONT_MANAGER) ? env.get(Environment.FONT_MANAGER).revision() : 0L;
            var style = TextStyle.builder(fonts, fontSize).build();
            var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                    TextDirection.AUTO, TextAlign.START, rev, 1);
            return runtime().textLayoutEngine().layout(TextParagraph.of(text, style), limits);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(limits.maxWidth(), limits.maxHeight());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect box) {
            if (!open.peek() || box.isEmpty()) return;
            var tokens = Material3Tokens.from(environment());
            var colors = tokens.colors();
            boolean vibrant = effectiveMenuStyle() == M3MenuStyle.VIBRANT;
            boolean grouped = effectiveMenuGrouped() && groupKeyFn != null;
            boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            float rh = rowHeight(tokens);
            float outer = (grouped || vibrant || tokens.motion().expressive())
                    ? tokens.shapes().large() : tokens.shapes().extraSmall();
            float inner = tokens.shapes().extraSmall();
            Color fill = vibrant ? colors.tertiaryContainer() : colors.surfaceContainer();
            Color baseInk = vibrant ? colors.onTertiaryContainer() : colors.onSurface();
            Color activeFill = vibrant ? colors.tertiary() : colors.secondaryContainer();
            Color activeInk = vibrant ? colors.onTertiary() : colors.onSecondaryContainer();
            float fontSize = tokens.typography().labelLarge().fontSize();

            measureTotalHeight();
            canvas.withClip(box, clip -> {
                float offsetY = -(float) scrollY;
                for (int g = 0; g < groupCards.size(); g++) {
                    float[] span = groupCards.get(g);
                    var cardRect = new Rect(0f, span[0] + offsetY, box.width(), span[1] - span[0]);
                    float topR = (grouped && g > 0) ? inner : outer;
                    float botR = (grouped && g + 1 < groupCards.size()) ? inner : outer;
                    var cardShape = RoundedRect.of(cardRect, new CornerRadii(topR, topR, botR, botR));
                    Material3Elevation.drawElevation(clip, cardShape, colors, 2, 1f);
                    clip.fillRoundedRect(cardShape, Brush.solid(fill));
                    final int groupId = g;
                    clip.withClip(cardShape, innerClip -> {
                        if (filteredItems.isEmpty()) {
                            @Nullable var emptyLayout = shapeLabel(emptyText, fontSize);
                            if (emptyLayout != null) {
                                float ey = CARD_PAD_Y + offsetY + (rh - emptyLayout.extent().height()) * 0.5f;
                                float ex = rtl ? box.width() - 16f - emptyLayout.extent().width() : 16f;
                                innerClip.drawGlyphRuns(emptyLayout.glyphRuns(), ex, ey,
                                        Brush.solid(M3StateLayer.overlayColor(baseInk, M3StateLayer.DISABLED_CONTENT_ALPHA)));
                            }
                            return;
                        }
                        @Nullable T currentSel = selected.peek();
                        for (int i = 0; i < filteredItems.size(); i++) {
                            if (rowGroups[i] != groupId) continue;
                            float ry = rowTops[i] + offsetY;
                            var rowRect = new Rect(0f, ry, box.width(), rh);
                            T item = filteredItems.get(i);
                            boolean isSelected = Objects.equals(item, currentSel);
                            boolean isHighlighted = i == highlightedIndex;
                            Color ink = baseInk;
                            if (vibrant && (isSelected || isHighlighted)) {
                                var pill = RoundedRect.of(rowRect.inset(4f, 1f), CornerRadii.all(tokens.shapes().medium()));
                                innerClip.fillRoundedRect(pill, Brush.solid(activeFill));
                                ink = activeInk;
                            } else if (isSelected) {
                                innerClip.fillRect(rowRect, Brush.solid(activeFill));
                                ink = activeInk;
                            } else if (isHighlighted) {
                                innerClip.fillRect(rowRect, Brush.solid(
                                        M3StateLayer.overlayColor(baseInk, M3StateLayer.HOVER_ALPHA)));
                            }
                            @Nullable var shaped = shapeLabel(labelFn.apply(item), fontSize);
                            if (shaped != null) {
                                float tx = rtl ? box.width() - 16f - shaped.extent().width() : 16f;
                                float ty = ry + (rh - shaped.extent().height()) * 0.5f;
                                innerClip.drawGlyphRuns(shaped.glyphRuns(), tx, ty, Brush.solid(ink));
                            }
                        }
                    });
                    if (Theme.from(environment()).appearance() == ThemeAppearance.HIGH_CONTRAST) {
                        clip.strokeRoundedRect(cardShape, 1f, Brush.solid(colors.outline()));
                    }
                }
            });
        }
    }
}
