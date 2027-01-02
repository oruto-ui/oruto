package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Insets;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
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
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.WrapWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.GradientInterpolation;
import org.glavo.oruto.scene.GradientSpread;
import org.glavo.oruto.scene.LinearGradient;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Multi-stop visual gradient editor bound directly to {@link ColorStop} lists and
/// {@link GradientInterpolation}, with checkerboard alpha preview, tear-off removal,
/// stable drag identity across reordering, and anchored {@link ColorPickerWidget} editing.
@NotNullByDefault
public final class GradientEditorWidget extends Component {
    /// Preferred logical width of the gradient stop editor bar.
    static final float DEFAULT_WIDTH = 288f;
    /// Logical height of the gradient bar preview strip.
    static final float BAR_HEIGHT = 28f;
    /// Horizontal padding keeping endpoint stop markers fully inside the widget bounds.
    private static final float BAR_INSET_X = 9f;
    /// Vertical gap between the bottom of the gradient bar and the stop marker rail.
    private static final float MARKER_GAP_Y = 3f;
    /// Total height of a teardrop/pin stop marker.
    static final float MARKER_HEIGHT = 18f;
    /// Half-width of a teardrop/pin stop marker.
    private static final float MARKER_HALF_WIDTH = 7f;
    /// Total control height combining bar and marker rail.
    static final float CONTROL_HEIGHT = BAR_HEIGHT + MARKER_GAP_Y + MARKER_HEIGHT + 2f;
    /// Downward drag distance in logical pixels past which a stop tears off for removal.
    static final float TEAR_OFF_THRESHOLD = 36f;
    /// Generous hit-test expansion applied to stop markers.
    private static final Insets MARKER_HIT_INSETS = Insets.all(6f);
    /// Double-click detection window in nanoseconds (400ms).
    private static final long DOUBLE_CLICK_NANOS = 400_000_000L;
    /// Fine drag rounding precision when Shift is held.
    private static final float SHIFT_FINE_STEP = 0.001f;
    /// Coarse snap step when Ctrl/Meta is held.
    private static final float CTRL_SNAP_STEP = 0.05f;
    /// Base keyboard nudge step when Shift+Left/Right is pressed.
    private static final float KEY_STEP = 0.01f;
    /// Coarse keyboard nudge step when Ctrl+Left/Right is pressed.
    private static final float KEY_STEP_COARSE = 0.05f;
    /// Subtle marker outline stroke.
    private static final Stroke MARKER_STROKE = Stroke.width(1.5f);
    /// Highlighted selected marker outline stroke.
    private static final Stroke SELECTED_MARKER_STROKE = Stroke.width(2f);

    /// Internal tracked stop entry carrying a monotonic identity unaffected by sorting.
    @NotNullByDefault
    record StopEntry(long id, float offset, Color color) {
        /// Converts this tracked entry back to a public {@link ColorStop}.
        ColorStop toColorStop() {
            return new ColorStop(Math.clamp(offset, 0f, 1f), color);
        }
    }

    /// Authoritative stop list signal.
    private final ReadableSignal<@Unmodifiable List<ColorStop>> stopsSource;
    /// Local stop storage when uncontrolled.
    private final @Nullable Signal<@Unmodifiable List<ColorStop>> localStops;
    /// Live stop change callback.
    private Consumer<@Unmodifiable List<ColorStop>> onChange;
    /// Optional atomic commit callback.
    private @Nullable Consumer<@Unmodifiable List<ColorStop>> onCommit;

    /// Authoritative interpolation working space signal.
    private ReadableSignal<GradientInterpolation> interpolationSource;
    /// Local interpolation storage when uncontrolled.
    private final Signal<GradientInterpolation> localInterpolation = Signal.of(GradientInterpolation.OKLAB);
    /// External interpolation change callback.
    private Consumer<GradientInterpolation> onInterpolationChange = _ -> {};

    /// Whether alpha checkerboard and alpha color editing are enabled.
    private boolean showAlpha = true;
    /// Whether the stop inspector row is rendered beneath the bar.
    private boolean showInspectorRow = true;
    /// Whether stops can be inserted or deleted (always keeping at least 2 stops).
    private boolean allowAddRemove = true;
    /// Whether interactive editing is locked.
    private boolean readOnly;
    /// Selectable gradient presets.
    private @Unmodifiable List<GradientPreset> presets = GradientPreset.STANDARD_PRESETS;

    /// Monotonic identity generator for tracked stops.
    private long nextStopId = 1L;
    /// Tracked stops ordered monotonically by offset (tie-broken by stable id).
    private final List<StopEntry> entries = new ArrayList<>();
    /// Last stop list emitted by this widget to avoid regenerating IDs on echo updates.
    private @Nullable @Unmodifiable List<ColorStop> lastEmitted;
    /// Stable ID of the currently selected stop (never an unstable sorted index).
    private long selectedStopId;
    /// Reactive offset percentage (0..100) mirrored to the inspector NumberField.
    private final Signal<Double> selectedOffsetPct = Signal.of(0.0);
    /// Reactive color of the currently selected stop mirrored to the swatch and ColorPicker.
    private final Signal<Color> selectedColor = Signal.of(Color.BLACK);
    /// Reactive open state for the anchored ColorPicker popover.
    private final BooleanSignal pickerOpen = Signal.ofBoolean(false);
    /// Reactive flag enabling/disabling the inspector delete button.
    private final BooleanSignal canDeleteSelected = Signal.ofBoolean(false);
    /// True while a programmatic sync is updating inspector signals to avoid feedback loops.
    private boolean syncingInspector;
    /// True when the user modified the active stop color inside the open ColorPicker popover.
    private boolean pickerDirty;
    /// Live gradient stop bar child control.
    private @Nullable GradientBar bar;
    /// Live inspector delete button synchronized with {@link #canDeleteSelected}.
    private @Nullable IconButtonWidget deleteButton;

    /// Initializes shared state for controlled and uncontrolled gradient editors.
    private GradientEditorWidget(
            @Nullable ReadableSignal<@Unmodifiable List<ColorStop>> externalStops,
            List<ColorStop> initialStops,
            Consumer<@Unmodifiable List<ColorStop>> onChange
    ) {
        var validated = validateStops(initialStops);
        this.localStops = externalStops == null ? Signal.of(validated) : null;
        this.stopsSource = externalStops == null ? Objects.requireNonNull(localStops) : externalStops;
        this.onChange = Objects.requireNonNull(onChange);
        this.interpolationSource = localInterpolation;
        this.onInterpolationChange = localInterpolation::set;
        rebuildEntries(validated, -1L);
        syncInspectorSignals();
        semanticRole(SemanticRole.GROUP);
    }

    /// Creates an uncontrolled gradient editor initialized with {@code initialStops}.
    public static GradientEditorWidget of(List<ColorStop> initialStops) {
        return new GradientEditorWidget(null, Objects.requireNonNull(initialStops, "initialStops"), _ -> {});
    }

    /// Creates a controlled gradient editor bound directly to {@code stops}.
    public static GradientEditorWidget controlled(
            ReadableSignal<@Unmodifiable List<ColorStop>> stops,
            Consumer<@Unmodifiable List<ColorStop>> onChange
    ) {
        Objects.requireNonNull(stops, "stops");
        Objects.requireNonNull(onChange, "onChange");
        return new GradientEditorWidget(stops, stops.peek(), onChange);
    }

    /// Replaces the live stop change listener.
    public GradientEditorWidget onChange(Consumer<@Unmodifiable List<ColorStop>> listener) {
        checkMutation();
        this.onChange = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Sets the atomic commit callback fired on release, add, delete, reverse, distribute, preset, or picker close.
    public GradientEditorWidget onCommit(@Nullable Consumer<@Unmodifiable List<ColorStop>> listener) {
        checkMutation();
        this.onCommit = listener;
        return this;
    }

    /// Sets the working interpolation space in uncontrolled mode.
    public GradientEditorWidget interpolation(GradientInterpolation space) {
        checkMutation();
        this.interpolationSource = localInterpolation;
        this.onInterpolationChange = localInterpolation::set;
        localInterpolation.set(Objects.requireNonNull(space, "space"));
        if (bar != null) bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Binds the interpolation working space to an external controlled signal.
    public GradientEditorWidget controlledInterpolation(
            ReadableSignal<GradientInterpolation> source,
            Consumer<GradientInterpolation> onInterpolationChange
    ) {
        checkMutation();
        this.interpolationSource = Objects.requireNonNull(source, "source");
        this.onInterpolationChange = Objects.requireNonNull(onInterpolationChange, "onInterpolationChange");
        if (bar != null) bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Toggles alpha checkerboard rendering and alpha stop editing.
    public GradientEditorWidget showAlpha(boolean enabled) {
        checkMutation();
        this.showAlpha = enabled;
        if (bar != null) bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Toggles the stop inspector row (swatch popover, percentage field, delete, reverse, distribute).
    public GradientEditorWidget showInspectorRow(boolean visible) {
        checkMutation();
        this.showInspectorRow = visible;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Toggles stop insertion and deletion (minimum of 2 stops is always enforced).
    public GradientEditorWidget allowAddRemove(boolean enabled) {
        checkMutation();
        this.allowAddRemove = enabled;
        updateCanDelete();
        return this;
    }

    /// Replaces selectable gradient presets; pass an empty list to hide presets.
    public GradientEditorWidget presets(List<GradientPreset> presets) {
        checkMutation();
        this.presets = List.copyOf(Objects.requireNonNull(presets, "presets"));
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Toggles read-only presentation.
    public GradientEditorWidget readOnly(boolean enabled) {
        checkMutation();
        this.readOnly = enabled;
        if (bar != null) bar.markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the current ordered {@link ColorStop} list.
    public @Unmodifiable List<ColorStop> stops() {
        syncFromSource();
        return snapshotStops();
    }

    /// Returns the active {@link GradientInterpolation} working space.
    public GradientInterpolation interpolation() {
        return interpolationSource.peek();
    }

    /// Returns the stable internal identity of the currently selected stop.
    public long selectedStopId() {
        return selectedStopId;
    }

    /// Returns the sorted index of the currently selected stop.
    public int selectedStopIndex() {
        return findIndexById(selectedStopId);
    }

    /// Returns whether the anchored {@link ColorPickerWidget} popover is currently open.
    public boolean isColorPickerOpen() {
        return pickerOpen.peek();
    }

    /// Returns the interactive gradient bar control once mounted.
    public @Nullable Widget barWidget() {
        return bar;
    }

    /// Exposes {@link SemanticRole#GROUP} for the composite gradient editor.
    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.GROUP;
    }

    /// Opens the anchored color picker popover for the currently selected stop.
    public void openColorPicker() {
        if (isEditingBlocked()) return;
        syncInspectorSignals();
        pickerDirty = false;
        pickerOpen.set(true);
    }

    /// Closes the anchored color picker popover, firing an atomic commit if the color changed.
    public void closeColorPicker() {
        if (!pickerOpen.peek()) return;
        pickerOpen.set(false);
        if (pickerDirty) {
            pickerDirty = false;
            if (onCommit != null) onCommit.accept(snapshotStops());
        }
    }

    /// Reverses all stop positions ({@code offset -> 1 - offset}) and commits atomically.
    public void reverseGradient() {
        if (isEditingBlocked()) return;
        syncFromSource();
        var updated = new ArrayList<StopEntry>(entries.size());
        for (var e : entries) {
            updated.add(new StopEntry(e.id(), 1f - e.offset(), e.color()));
        }
        updated.sort(Comparator.comparingDouble(StopEntry::offset).thenComparingLong(StopEntry::id));
        entries.clear();
        entries.addAll(updated);
        emitCurrent(true);
    }

    /// Distributes all stops evenly across {@code [0, 1]} preserving order and commits atomically.
    public void distributeEvenly() {
        if (isEditingBlocked()) return;
        syncFromSource();
        int n = entries.size();
        if (n < 2) return;
        var updated = new ArrayList<StopEntry>(n);
        for (int i = 0; i < n; i++) {
            var e = entries.get(i);
            float offset = (float) i / (n - 1);
            updated.add(new StopEntry(e.id(), offset, e.color()));
        }
        entries.clear();
        entries.addAll(updated);
        emitCurrent(true);
    }

    /// Applies {@code preset} (stops and interpolation space) and commits atomically.
    public void selectPreset(GradientPreset preset) {
        Objects.requireNonNull(preset, "preset");
        if (isEditingBlocked()) return;
        onInterpolationChange.accept(preset.interpolation());
        rebuildEntries(preset.stops(), -1L);
        emitCurrent(true);
    }

    /// Inserts a new stop at {@code offset}, sampling its color in the active interpolation space.
    public boolean insertStopAt(float offset, boolean commit) {
        if (!allowAddRemove || isEditingBlocked()) return false;
        syncFromSource();
        float clamped = Math.clamp(offset, 0f, 1f);
        var color = GradientStopSampler.sample(snapshotStops(), clamped, interpolation());
        long id = nextStopId++;
        entries.add(new StopEntry(id, clamped, color));
        sortEntries();
        selectedStopId = id;
        emitCurrent(commit);
        return true;
    }

    /// Removes the currently selected stop when {@code allowAddRemove} is true and more than 2 stops remain.
    public boolean removeSelectedStop() {
        return removeStopById(selectedStopId, true);
    }

    /// Removes stop {@code id} when allowed and at least two stops remain.
    boolean removeStopById(long id, boolean commit) {
        if (!allowAddRemove || isEditingBlocked()) return false;
        syncFromSource();
        if (entries.size() <= 2) return false;
        int idx = findIndexById(id);
        if (idx < 0) return false;
        entries.remove(idx);
        if (selectedStopId == id) {
            selectedStopId = entries.get(Math.clamp(idx - 1, 0, entries.size() - 1)).id();
        }
        emitCurrent(commit);
        return true;
    }

    /// Splits halfway between the selected stop and its nearest neighbor, selecting the new stop.
    public boolean splitSelectedStop() {
        if (!allowAddRemove || isEditingBlocked()) return false;
        syncFromSource();
        int idx = findIndexById(selectedStopId);
        if (idx < 0 || entries.size() < 2) return false;
        int neighbor = idx < entries.size() - 1 ? idx + 1 : idx - 1;
        float mid = (entries.get(idx).offset() + entries.get(neighbor).offset()) * 0.5f;
        return insertStopAt(mid, true);
    }

    /// Whether editing gestures are currently blocked.
    boolean isEditingBlocked() {
        return readOnly || SkinDrawing.isEffectivelyDisabled(this);
    }

    /// Validates that {@code raw} contains at least two stops and returns a sorted immutable copy.
    private static @Unmodifiable List<ColorStop> validateStops(List<ColorStop> raw) {
        if (raw.size() < 2) {
            throw new IllegalArgumentException("GradientEditor requires at least 2 stops");
        }
        var copy = new ArrayList<>(raw);
        copy.sort(Comparator.comparingDouble(ColorStop::offset));
        return List.copyOf(copy);
    }

    /// Synchronizes internal tracked entries from external signal updates while preserving IDs on echo.
    void syncFromSource() {
        var incoming = stopsSource.peek();
        if (sameStops(incoming, lastEmitted)) return;
        rebuildEntries(validateStops(incoming), selectedStopId);
        lastEmitted = List.copyOf(incoming);
        syncInspectorSignals();
    }

    /// Rebuilds internal {@link StopEntry} storage from {@code stops}, preserving the selected stop index when {@code preferredId > 0}.
    private void rebuildEntries(@Unmodifiable List<ColorStop> stops, long preferredId) {
        int prevIdx = preferredId > 0L ? findIndexById(preferredId) : -1;
        entries.clear();
        for (var stop : stops) {
            entries.add(new StopEntry(nextStopId++, Math.clamp(stop.offset(), 0f, 1f), stop.color()));
        }
        sortEntries();
        if (prevIdx >= 0) {
            selectedStopId = entries.get(Math.clamp(prevIdx, 0, entries.size() - 1)).id();
        } else {
            selectedStopId = entries.getFirst().id();
        }
    }

    /// Sorts {@link #entries} by offset with stable ID tie-breaking so sibling swaps never steal selection.
    private void sortEntries() {
        entries.sort(Comparator.comparingDouble(StopEntry::offset).thenComparingLong(StopEntry::id));
    }

    /// Returns the index in {@link #entries} matching {@code id}, or -1 when absent.
    int findIndexById(long id) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id() == id) return i;
        }
        return -1;
    }

    /// Returns an immutable {@link ColorStop} snapshot derived from {@link #entries}.
    @Unmodifiable List<ColorStop> snapshotStops() {
        var out = new ArrayList<ColorStop>(entries.size());
        for (var e : entries) {
            out.add(e.toColorStop());
        }
        return List.copyOf(out);
    }

    /// Emits the current tracked stops to local storage, {@code onChange}, and optionally {@code onCommit}.
    void emitCurrent(boolean commit) {
        var snap = snapshotStops();
        lastEmitted = snap;
        if (localStops != null) localStops.set(snap);
        syncInspectorSignals();
        onChange.accept(snap);
        if (commit && onCommit != null) onCommit.accept(snap);
        if (bar != null) {
            bar.markDirty(DirtyDomain.PAINT);
            bar.invalidateHitGeometry();
        }
    }

    /// Updates reactive inspector signals from the currently selected stop without triggering feedback loops.
    void syncInspectorSignals() {
        syncingInspector = true;
        try {
            int idx = findIndexById(selectedStopId);
            if (idx < 0 && !entries.isEmpty()) {
                selectedStopId = entries.getFirst().id();
                idx = 0;
            }
            if (idx >= 0) {
                var e = entries.get(idx);
                selectedOffsetPct.set(Math.round(e.offset() * 1000.0) / 10.0);
                selectedColor.set(e.color().toSRGB());
            }
            updateCanDelete();
        } finally {
            syncingInspector = false;
        }
    }

    /// Updates {@link #canDeleteSelected} based on {@code allowAddRemove} and stop count.
    private void updateCanDelete() {
        boolean canDelete = allowAddRemove && entries.size() > 2 && !readOnly;
        canDeleteSelected.set(canDelete);
        if (deleteButton != null) {
            deleteButton.disabled(!canDelete);
        }
    }

    /// Updates the offset of stop {@code id}, re-sorts stably, and keeps {@code selectedStopId} anchored.
    void updateStopOffset(long id, float offset, boolean commit) {
        int idx = findIndexById(id);
        if (idx < 0) return;
        var current = entries.get(idx);
        entries.set(idx, new StopEntry(id, Math.clamp(offset, 0f, 1f), current.color()));
        sortEntries();
        selectedStopId = id;
        emitCurrent(commit);
    }

    /// Updates the color of the currently selected stop and marks the open picker dirty.
    private void updateSelectedColor(Color color) {
        if (syncingInspector || isEditingBlocked()) return;
        int idx = findIndexById(selectedStopId);
        if (idx < 0) return;
        var current = entries.get(idx);
        Color normalized = showAlpha ? color.toSRGB()
                : Color.srgb(color.toSRGB().c0(), color.toSRGB().c1(), color.toSRGB().c2(), 1f);
        entries.set(idx, new StopEntry(current.id(), current.offset(), normalized));
        pickerDirty = true;
        emitCurrent(false);
    }

    /// Compares two stop lists for identical length, offsets, and quantized RGBA colors.
    private static boolean sameStops(@Nullable List<ColorStop> a, @Nullable List<ColorStop> b) {
        if (a == b) return true;
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            var sa = a.get(i);
            var sb = b.get(i);
            if (Math.abs(sa.offset() - sb.offset()) > 1e-6f
                    || sa.color().toRGBA8() != sb.color().toRGBA8()) {
                return false;
            }
        }
        return true;
    }

    /// Keeps internal entries and inspector signals synced with external controlled updates.
    @Override
    protected void onMount() {
        super.onMount();
        var guard = mountGuard();
        mountScope().effect(() -> {
            var incoming = stopsSource.get();
            if (!sameStops(incoming, lastEmitted)) {
                rebuildEntries(validateStops(incoming), selectedStopId);
                lastEmitted = List.copyOf(incoming);
                runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    syncInspectorSignals();
                    if (bar != null) {
                        bar.markDirty(DirtyDomain.PAINT);
                        bar.invalidateHitGeometry();
                    }
                });
            }
        });
    }

    /// Builds the interpolation switcher, gradient stop bar, inspector row, and preset chips.
    @Override
    protected Widget build(BuildContext cx) {
        var rows = new ArrayList<Widget>(4);

        var interpSwitch = SegmentedControlWidget.controlled(List.of(
                SegmentOption.of(GradientInterpolation.SRGB, "sRGB"),
                SegmentOption.of(GradientInterpolation.LINEAR_SRGB, "Linear"),
                SegmentOption.of(GradientInterpolation.OKLAB, "OKLab")),
                interpolationSource, next -> {
                    if (isEditingBlocked()) return;
                    onInterpolationChange.accept(next);
                    if (bar != null) bar.markDirty(DirtyDomain.PAINT);
                }).size(ControlSize.S).fullWidth(true);
        rows.add(interpSwitch);

        var stopBar = new GradientBar(this);
        bar = stopBar;
        if (!showInspectorRow) {
            rows.add(wrapWithColorPopover(stopBar));
        } else {
            rows.add(stopBar);
        }

        if (showInspectorRow) {
            var swatchBtn = new SwatchTrigger(this);
            var swatchPopover = wrapWithColorPopover(swatchBtn);
            var offsetField = NumberFieldWidget.controlled(selectedOffsetPct, pct -> {
                if (syncingInspector || isEditingBlocked()) return;
                updateStopOffset(selectedStopId, (float) (Math.clamp(pct, 0.0, 100.0) / 100.0), true);
            }).range(0.0, 100.0).step(1.0).fractionDigits(0, 1).suffix("%").size(ControlSize.S);
            var deleteBtn = IconButtonWidget.of(StandardIcon.CLOSE, "Delete stop", this::removeSelectedStop)
                    .size(ControlSize.S).controlStyle(ControlStyle.OUTLINE);
            deleteBtn.disabled(!canDeleteSelected.peek());
            deleteButton = deleteBtn;
            var reverseBtn = ActionButtonWidget.of("Reverse", this::reverseGradient)
                    .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S);
            var distBtn = ActionButtonWidget.of("Distribute", this::distributeEvenly)
                    .variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE).size(ControlSize.S);
            var inspector = FlexWidget.create(FlexDirection.INLINE)
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(swatchPopover, FlexLayoutData.grow(1f).applyTo(offsetField), deleteBtn, reverseBtn, distBtn);
            rows.add(inspector);
        }

        if (!presets.isEmpty()) {
            var presetButtons = new ArrayList<Widget>(presets.size());
            for (var preset : presets) {
                presetButtons.add(ActionButtonWidget.of(preset.name(), () -> selectPreset(preset))
                        .variant(ControlVariant.SECONDARY)
                        .controlStyle(ControlStyle.OUTLINE)
                        .size(ControlSize.S));
            }
            rows.add(WrapWidget.create().gap(4f)
                    .children(presetButtons.toArray(Widget[]::new)));
        }

        return FlexWidget.create(FlexDirection.BLOCK)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(rows.toArray(Widget[]::new));
    }

    /// Wraps {@code anchor} in an anchored {@link PopoverWidget} hosting an inline {@link ColorPickerWidget}.
    private PopoverWidget wrapWithColorPopover(Widget anchor) {
        return PopoverWidget.controlled(anchor, pickerOpen, next -> {
            if (next) {
                openColorPicker();
            } else {
                closeColorPicker();
            }
        }, () -> ColorPickerWidget.panelControlled(selectedColor, this::updateSelectedColor)
                .showAlpha(showAlpha))
                .placement(PopoverPlacement.BOTTOM_START)
                .padding(12f, 12f);
    }

    /// Returns the bar fill rectangle within control-local bounds {@code box}.
    static Rect barRect(Rect box) {
        float w = Math.max(1f, box.width() - BAR_INSET_X * 2f);
        return new Rect(box.x() + BAR_INSET_X, box.y() + 1f, w, BAR_HEIGHT);
    }

    /// Maps normalized stop offset {@code [0, 1]} to X coordinate on the bar.
    static float offsetToX(Rect barRect, float offset) {
        return barRect.x() + Math.clamp(offset, 0f, 1f) * barRect.width();
    }

    /// Maps local X coordinate to clamped normalized offset {@code [0, 1]}.
    static float xToOffset(Rect barRect, float x) {
        return Math.clamp((x - barRect.x()) / Math.max(1f, barRect.width()), 0f, 1f);
    }

    /// Quantizes {@code value} to the nearest multiple of {@code step}.
    private static float quantizeStep(float value, float step) {
        return Math.clamp(Math.round(value / step) * step, 0f, 1f);
    }

    /// Interactive gradient preview bar and teardrop stop marker rail.
    @NotNullByDefault
    static final class GradientBar extends ThemedControl<GradientBar> {
        /// Owning gradient editor state.
        final GradientEditorWidget owner;
        /// Active pointer capture id or -1 when idle.
        int activePointer = -1;
        /// Stable ID of the stop currently being dragged, or -1 when idle.
        long draggingStopId = -1L;
        /// Vertical drag offset below the marker rail used for tear-off preview and threshold check.
        float tearOffOffsetY;
        /// Pre-drag entry backup for Right-click / Escape rollback.
        @Nullable List<StopEntry> dragBackup;
        /// Pre-drag selected stop ID for rollback.
        long dragBackupSelectedId;
        /// True if any stop position or membership changed during this drag.
        boolean dragMutated;
        /// Timestamp of the last primary click on a stop for double-click ColorPicker opening.
        long lastClickNanos;
        /// Stable stop ID clicked most recently for double-click matching.
        long lastClickStopId = -1L;

        /// Creates the interactive gradient stop bar control.
        GradientBar(GradientEditorWidget owner) {
            super(new BarBehavior(), new BarSkin());
            this.owner = owner;
            semanticName("Gradient stops");
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Watches stop list and interpolation signals for repaints and hit geometry updates.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                owner.stopsSource.get();
                owner.interpolationSource.get();
            });
            mountScope().effect(() -> {
                owner.stopsSource.get();
                owner.interpolationSource.get();
                markHitGeometryDirty();
            });
        }

        /// Clears active capture state on unmount.
        @Override
        protected void onUnmount() {
            activePointer = -1;
            draggingStopId = -1L;
            tearOffOffsetY = 0f;
            super.onUnmount();
        }

        /// Exposes {@link SemanticRole#GROUP}; individual stops are exposed as {@link SemanticRole#SLIDER} sub-parts.
        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.GROUP;
        }

        /// Exposes {@link #markHitGeometryDirty()} to the owning editor.
        void invalidateHitGeometry() {
            markHitGeometryDirty();
        }

        /// Requests keyboard focus on the bar.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }

        /// Returns local control bounds.
        Rect localBounds() {
            var geom = layoutGeometry();
            if (geom != null) {
                return new Rect(0f, 0f, geom.logicalBounds().width(), geom.logicalBounds().height());
            }
            var entry = hitEntry();
            return new Rect(0f, 0f, entry.worldBounds().width(), entry.worldBounds().height());
        }

        /// Finds the stop entry whose marker contains {@code (lx, ly)}, returning its stable ID or -1.
        long hitStopMarker(float lx, float ly) {
            var bar = barRect(localBounds());
            float markerTop = bar.maxY() + MARKER_GAP_Y;
            float hitTop = markerTop - 6f;
            float hitBottom = markerTop + MARKER_HEIGHT + 6f;
            if (ly < hitTop || ly > hitBottom) return -1L;
            float hitHalfW = MARKER_HALF_WIDTH + 6f;
            // Search selected stop first so overlapping pins prioritize the active handle.
            int selIdx = owner.findIndexById(owner.selectedStopId);
            if (selIdx >= 0) {
                var sel = owner.entries.get(selIdx);
                if (Math.abs(lx - offsetToX(bar, sel.offset())) <= hitHalfW) {
                    return sel.id();
                }
            }
            for (int i = owner.entries.size() - 1; i >= 0; i--) {
                var entry = owner.entries.get(i);
                if (Math.abs(lx - offsetToX(bar, entry.offset())) <= hitHalfW) {
                    return entry.id();
                }
            }
            return -1L;
        }

        /// Begins dragging stop {@code stopId} with snapshot backup for rollback cancellation.
        void beginStopDrag(RoutedEventContext<PointerEvent> cx, long stopId, boolean alreadyInserted) {
            focusSelf();
            activePointer = cx.event().pointerId();
            draggingStopId = stopId;
            tearOffOffsetY = 0f;
            dragMutated = alreadyInserted;
            dragBackup = new ArrayList<>(owner.entries);
            dragBackupSelectedId = owner.selectedStopId;
            owner.selectedStopId = stopId;
            owner.syncInspectorSignals();
            runtime().inputDispatcher().setPointerCapture(activePointer, this, null);
            setPseudoState(PseudoState.PRESSED, true);
            markDirty(DirtyDomain.PAINT);
        }

        /// Updates the dragged stop's offset and tear-off preview state.
        void updateStopDrag(RoutedEventContext<PointerEvent> cx) {
            if (draggingStopId < 0L) return;
            var bar = barRect(localBounds());
            float offset = xToOffset(bar, cx.localX());
            int mods = cx.event().modifiersMask();
            if ((mods & (KeyEvent.CTRL | KeyEvent.META)) != 0) {
                offset = quantizeStep(offset, CTRL_SNAP_STEP);
            } else if ((mods & KeyEvent.SHIFT) != 0) {
                offset = quantizeStep(offset, SHIFT_FINE_STEP);
            }
            float railBottom = bar.maxY() + MARKER_GAP_Y + MARKER_HEIGHT;
            tearOffOffsetY = Math.max(0f, cx.localY() - railBottom);
            dragMutated = true;
            owner.updateStopOffset(draggingStopId, offset, false);
        }

        /// Completes the active stop drag, performing tear-off removal when dragged past {@link #TEAR_OFF_THRESHOLD}.
        void finishStopDrag() {
            if (activePointer >= 0) {
                runtime().inputDispatcher().releasePointerCapture(activePointer);
                activePointer = -1;
            }
            long id = draggingStopId;
            boolean shouldTearOff = owner.allowAddRemove
                    && owner.entries.size() > 2
                    && tearOffOffsetY >= TEAR_OFF_THRESHOLD;
            boolean mutated = dragMutated;
            draggingStopId = -1L;
            tearOffOffsetY = 0f;
            dragMutated = false;
            dragBackup = null;
            setPseudoState(PseudoState.PRESSED, false);

            if (shouldTearOff && id > 0L) {
                lastClickStopId = -1L;
                owner.removeStopById(id, true);
            } else if (mutated && owner.onCommit != null) {
                lastClickStopId = -1L;
                owner.onCommit.accept(owner.snapshotStops());
            } else if (mutated) {
                lastClickStopId = -1L;
            }
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
        }

        /// Cancels the active stop drag and restores the pre-drag snapshot without firing {@code onCommit}.
        boolean cancelStopDrag() {
            if (draggingStopId < 0L) return false;
            if (activePointer >= 0) {
                runtime().inputDispatcher().releasePointerCapture(activePointer);
                activePointer = -1;
            }
            if (dragBackup != null) {
                owner.entries.clear();
                owner.entries.addAll(dragBackup);
                owner.selectedStopId = dragBackupSelectedId;
                owner.emitCurrent(false);
            }
            draggingStopId = -1L;
            lastClickStopId = -1L;
            tearOffOffsetY = 0f;
            dragMutated = false;
            dragBackup = null;
            setPseudoState(PseudoState.PRESSED, false);
            markDirty(DirtyDomain.PAINT);
            markHitGeometryDirty();
            return true;
        }

        /// Selects the adjacent stop offset by {@code delta} (+1 right, -1 left).
        void selectAdjacent(int delta) {
            int idx = owner.findIndexById(owner.selectedStopId);
            if (idx < 0 || owner.entries.isEmpty()) return;
            int next = Math.clamp(idx + delta, 0, owner.entries.size() - 1);
            owner.selectedStopId = owner.entries.get(next).id();
            owner.syncInspectorSignals();
            markDirty(DirtyDomain.PAINT);
        }

        /// Shifts the currently selected stop offset by {@code delta} and commits atomically.
        void nudgeSelected(float delta) {
            if (owner.isEditingBlocked()) return;
            int idx = owner.findIndexById(owner.selectedStopId);
            if (idx < 0) return;
            float next = Math.clamp(owner.entries.get(idx).offset() + delta, 0f, 1f);
            owner.updateStopOffset(owner.selectedStopId, next, true);
        }
    }

    /// Pointer and keyboard interaction behavior for {@link GradientBar}.
    @NotNullByDefault
    private static final class BarBehavior implements ControlBehavior<GradientBar> {
        /// Handles marker drag, double-click ColorPicker, empty-rail click-to-insert, and Right-click cancel.
        @Override
        public void pointer(GradientBar c, RoutedEventContext<PointerEvent> cx) {
            var e = cx.event();
            if (e.action() == PointerAction.DOWN && e.button() == 2 && c.draggingStopId >= 0L) {
                c.cancelStopDrag();
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            if (e.action() == PointerAction.DOWN && e.button() <= 1 && c.activePointer < 0) {
                c.focusSelf();
                if (c.owner.isEditingBlocked()) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                long hitId = c.hitStopMarker(cx.localX(), cx.localY());
                if (hitId >= 0L) {
                    long now = e.timestampNanos();
                    boolean isDouble = hitId == c.lastClickStopId && (now - c.lastClickNanos) <= DOUBLE_CLICK_NANOS;
                    c.lastClickNanos = now;
                    c.lastClickStopId = hitId;
                    c.owner.selectedStopId = hitId;
                    c.owner.syncInspectorSignals();
                    if (isDouble) {
                        c.owner.openColorPicker();
                    } else {
                        c.beginStopDrag(cx, hitId, false);
                    }
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                // Click empty space on the gradient bar or rail inserts a new interpolated stop.
                if (c.owner.allowAddRemove) {
                    var bar = barRect(c.localBounds());
                    if (cx.localX() >= bar.x() - 4f && cx.localX() <= bar.maxX() + 4f) {
                        var backup = new ArrayList<>(c.owner.entries);
                        long backupSel = c.owner.selectedStopId;
                        float offset = xToOffset(bar, cx.localX());
                        if (c.owner.insertStopAt(offset, false)) {
                            c.beginStopDrag(cx, c.owner.selectedStopId, true);
                            c.dragBackup = backup;
                            c.dragBackupSelectedId = backupSel;
                            cx.preventDefault();
                            cx.stopPropagation();
                        }
                    }
                }
            } else if (e.pointerId() == c.activePointer && e.action() == PointerAction.MOVE) {
                if ((e.buttonsMask() & 2) != 0) {
                    c.cancelStopDrag();
                } else {
                    c.updateStopDrag(cx);
                }
                cx.preventDefault();
                cx.stopPropagation();
            } else if (e.pointerId() == c.activePointer
                    && (e.action() == PointerAction.UP || e.action() == PointerAction.CANCEL)) {
                if (e.action() == PointerAction.CANCEL) c.cancelStopDrag();
                else c.finishStopDrag();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Handles stop selection, Shift/Ctrl nudging, Insert split, Delete removal, Enter picker, and Escape cancel.
        @Override
        public void key(GradientBar c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() != KeyAction.DOWN) return;
            int mods = cx.event().modifiersMask();
            boolean shift = (mods & KeyEvent.SHIFT) != 0;
            boolean ctrl = (mods & (KeyEvent.CTRL | KeyEvent.META)) != 0;
            switch (cx.event().physicalKey()) {
                case ESCAPE -> {
                    if (c.cancelStopDrag()) {
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                }
                case LEFT -> {
                    if (ctrl) c.nudgeSelected(-KEY_STEP_COARSE);
                    else if (shift) c.nudgeSelected(-KEY_STEP);
                    else c.selectAdjacent(-1);
                    cx.preventDefault();
                }
                case RIGHT -> {
                    if (ctrl) c.nudgeSelected(KEY_STEP_COARSE);
                    else if (shift) c.nudgeSelected(KEY_STEP);
                    else c.selectAdjacent(1);
                    cx.preventDefault();
                }
                case INSERT -> {
                    if (c.owner.splitSelectedStop()) cx.preventDefault();
                }
                case DELETE, BACKSPACE -> {
                    if (c.owner.removeSelectedStop()) cx.preventDefault();
                }
                case ENTER, SPACE -> {
                    c.owner.openColorPicker();
                    cx.preventDefault();
                }
                default -> {}
            }
        }
    }

    /// Vector skin painting the checkerboard backdrop, linear gradient bar, and teardrop stop pins.
    @NotNullByDefault
    private static final class BarSkin implements ControlSkin<GradientBar> {
        /// Measures the preferred gradient bar and marker rail dimensions.
        @Override
        public LayoutMetrics measure(GradientBar c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(DEFAULT_WIDTH, CONTROL_HEIGHT));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Publishes per-stop {@link SemanticRole#SLIDER} sub-parts with percentage and hex description.
        @Override
        public @Unmodifiable List<SubPart> subParts(GradientBar c, Rect bounds) {
            if (bounds.isEmpty()) return List.of();
            var bar = barRect(bounds);
            float markerTop = bar.maxY() + MARKER_GAP_Y;
            var owner = c.owner;
            var parts = new ArrayList<SubPart>(owner.entries.size());
            for (var entry : owner.entries) {
                float mx = offsetToX(bar, entry.offset());
                var rect = new Rect(mx - MARKER_HALF_WIDTH, markerTop, MARKER_HALF_WIDTH * 2f, MARKER_HEIGHT);
                int pct = Math.round(entry.offset() * 100f);
                String name = "Stop " + pct + "% " + GradientStopSampler.formatHex(entry.color(), owner.showAlpha);
                parts.add(new SubPart(PartId.of("GradientStop_" + entry.id()), rect, false, true,
                        SemanticRole.SLIDER, name, 0d, 1d, (double) entry.offset(), null, MARKER_HIT_INSETS));
            }
            return List.copyOf(parts);
        }

        /// Paints checkerboard underlay, {@link LinearGradient} fill, border, and stop marker pins.
        @Override
        public void paint(GradientBar c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var owner = c.owner;
            var p = c.theme().palette();
            var bar = barRect(box);
            var barShape = RoundedRect.of(bar.x(), bar.y(), bar.width(), bar.height(), 6f);
            if (owner.showAlpha) {
                ColorPickerChannelSliders.paintCheckerboard(canvas, barShape, 5f);
            }
            var grad = new LinearGradient(
                    new Point(bar.x(), bar.y()),
                    new Point(bar.maxX(), bar.y()),
                    owner.snapshotStops(),
                    GradientSpread.CLAMP,
                    owner.interpolation());
            canvas.fillRoundedRect(barShape, grad);
            canvas.strokeRoundedRect(barShape, 1f, Brush.solid(p.border()));

            float markerTop = bar.maxY() + MARKER_GAP_Y;
            for (var entry : owner.entries) {
                if (entry.id() == owner.selectedStopId) continue;
                paintMarker(canvas, bar, markerTop, entry, false, c.draggingStopId == entry.id(),
                        c.tearOffOffsetY, owner, p.surface(), p.border(), p.accent());
            }
            int selIdx = owner.findIndexById(owner.selectedStopId);
            if (selIdx >= 0) {
                var sel = owner.entries.get(selIdx);
                paintMarker(canvas, bar, markerTop, sel, true, c.draggingStopId == sel.id(),
                        c.tearOffOffsetY, owner, p.surface(), p.border(), p.accent());
            }
            c.ring(canvas, box, 6f, null);
        }

        /// Draws one teardrop/pin marker with inner color swatch and tear-off opacity affordance.
        private static void paintMarker(Canvas canvas, Rect bar, float markerTop, StopEntry entry,
                                        boolean selected, boolean dragging, float tearOffY,
                                        GradientEditorWidget owner, Color surface, Color border, Color accent) {
            float mx = offsetToX(bar, entry.offset());
            float dy = dragging ? Math.min(tearOffY, TEAR_OFF_THRESHOLD + 8f) * 0.35f : 0f;
            float top = markerTop + dy;
            boolean tearingOff = dragging && owner.allowAddRemove && owner.entries.size() > 2 && tearOffY > 4f;
            float opacity = tearingOff
                    ? Math.clamp(1f - (tearOffY / TEAR_OFF_THRESHOLD) * 0.72f, 0.28f, 1f)
                    : 1f;

            var pin = Path.builder();
            pin.moveTo(mx, top);
            pin.lineTo(mx + MARKER_HALF_WIDTH, top + 6.5f);
            pin.lineTo(mx + MARKER_HALF_WIDTH, top + MARKER_HEIGHT - 2f);
            pin.lineTo(mx + MARKER_HALF_WIDTH - 2f, top + MARKER_HEIGHT);
            pin.lineTo(mx - MARKER_HALF_WIDTH + 2f, top + MARKER_HEIGHT);
            pin.lineTo(mx - MARKER_HALF_WIDTH, top + MARKER_HEIGHT - 2f);
            pin.lineTo(mx - MARKER_HALF_WIDTH, top + 6.5f);
            pin.closePath();
            var path = pin.build();

            java.util.function.Consumer<Canvas> draw = target -> {
                target.fillPath(path, FillRule.NON_ZERO, Brush.solid(surface));
                var swatch = RoundedRect.of(mx - 4.5f, top + 7f, 9f, 8.5f, 2f);
                Color color = entry.color().toSRGB();
                if (owner.showAlpha && color.alpha() < 0.999f) {
                    ColorPickerChannelSliders.paintCheckerboard(target, swatch, 3f);
                }
                target.fillRoundedRect(swatch, Brush.solid(color));
                target.strokePath(path, selected ? SELECTED_MARKER_STROKE : MARKER_STROKE,
                        Brush.solid(selected ? accent : border));
            };
            if (opacity < 0.999f) {
                canvas.withOpacity(opacity, draw);
            } else {
                draw.accept(canvas);
            }
        }
    }

    /// Compact swatch button in the inspector row opening the anchored {@link ColorPickerWidget} popover.
    @NotNullByDefault
    private static final class SwatchTrigger extends ThemedControl<SwatchTrigger> {
        /// Owning gradient editor state.
        final GradientEditorWidget owner;

        /// Creates the stop color swatch trigger.
        SwatchTrigger(GradientEditorWidget owner) {
            super(new SwatchBehavior(), new SwatchSkin());
            this.owner = owner;
            semanticName("Stop color");
            style(s -> s.cursor(CursorShape.POINTER));
        }

        /// Watches selected stop color and popover state.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                owner.selectedColor.get();
                owner.pickerOpen.get();
            });
        }

        /// Exposes button semantics.
        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.BUTTON;
        }

        /// Toggles the anchored color picker popover.
        void toggle() {
            if (owner.isEditingBlocked()) return;
            if (owner.pickerOpen.peek()) owner.closeColorPicker();
            else owner.openColorPicker();
        }

        /// Requests keyboard focus on this trigger.
        void focusSelf() {
            runtime().focusManager().requestFocus(new FocusTarget(this), FocusOrigin.POINTER);
        }
    }

    /// Input behavior for {@link SwatchTrigger}.
    @NotNullByDefault
    private static final class SwatchBehavior implements ControlBehavior<SwatchTrigger> {
        /// Opens or closes the popover on primary press.
        @Override
        public void pointer(SwatchTrigger c, RoutedEventContext<PointerEvent> cx) {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1 && !c.owner.isEditingBlocked()) {
                c.focusSelf();
                c.toggle();
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Toggles on Enter or Space.
        @Override
        public void key(SwatchTrigger c, RoutedEventContext<KeyEvent> cx) {
            if (cx.event().action() == KeyAction.DOWN && !c.owner.isEditingBlocked()
                    && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                c.toggle();
                cx.preventDefault();
            }
        }

        /// Supports assistive click activation.
        @Override
        public boolean perform(SwatchTrigger c, @Nullable PartId part, SemanticAction action, @Nullable Object value) {
            if (action != SemanticAction.CLICK || c.owner.isEditingBlocked()) return false;
            c.toggle();
            return true;
        }
    }

    /// Draws the square swatch button previewing the currently selected stop's color over checkerboard.
    @NotNullByDefault
    private static final class SwatchSkin implements ControlSkin<SwatchTrigger> {
        /// Reserves a compact square swatch button matching small form controls.
        @Override
        public LayoutMetrics measure(SwatchTrigger c, LayoutContext cx, BoxConstraints limits) {
            float edge = c.theme().height(ControlSize.S);
            return LayoutMetrics.of(edge, edge);
        }

        /// Paints checkerboard, active stop color, and selection/focus border.
        @Override
        public void paint(SwatchTrigger c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 5f);
            Color color = c.owner.selectedColor.peek();
            if (c.owner.showAlpha && color.alpha() < 0.999f) {
                ColorPickerChannelSliders.paintCheckerboard(canvas, shape, 4f);
            }
            canvas.fillRoundedRect(shape, Brush.solid(color));
            boolean open = c.owner.pickerOpen.peek();
            canvas.strokeRoundedRect(shape, open ? 2f : 1f, Brush.solid(open ? p.accent() : p.border()));
            c.ring(canvas, box, 5f, null);
        }
    }
}
