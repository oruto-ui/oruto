package org.glavo.oruto.widgets.osk;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixSelectionMode;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Theme-aware, non-focus-stealing virtual on-screen keyboard backed by a single
/// {@link ButtonMatrixWidget} with pluggable IME candidate bar and gamepad cursor navigation.
@NotNullByDefault
public final class OSKKeyboardWidget extends Component {
    /// Initial delay before repeating a held repeatable key (delegated to {@link ButtonMatrixWidget}).
    public static final Duration REPEAT_INITIAL_DELAY = ButtonMatrixWidget.REPEAT_INITIAL_DELAY;
    /// Interval between repeated activations while a repeatable key remains held.
    public static final Duration REPEAT_INTERVAL = ButtonMatrixWidget.REPEAT_INTERVAL;

    /// Immutable snapshot identifying a keyboard matrix configuration.
    @NotNullByDefault
    private record MatrixState(OSKLayerSpec layer, boolean shifted) {}

    /// Dispatches key actions and owns modifier and IME state.
    private final OSKInputDispatcher input;
    /// Maintains the virtual cursor independently of real keyboard focus.
    private final OSKGamepadNavigator gamepad;
    /// Active keyboard layout definition.
    private final Signal<OSKLayout> layout;
    /// Currently selected layer identifier within {@link #layout}.
    private final Signal<String> layerId;
    /// Maps cell IDs in the active matrix back to their {@link OSKKeySpec}.
    private Map<String, OSKKeySpec> activeSpecs = Map.of();

    /// Creates a keyboard targeting the client supplied by {@code targetResolver} with the default QWERTY layout.
    public OSKKeyboardWidget(Supplier<@Nullable TextInputClient> targetResolver) {
        this(targetResolver, OSKLayouts.qwerty());
    }

    /// Creates a keyboard targeting the client supplied by {@code targetResolver} with an initial layout.
    public OSKKeyboardWidget(Supplier<@Nullable TextInputClient> targetResolver, OSKLayout initialLayout) {
        input = new OSKInputDispatcher(this, targetResolver);
        gamepad = new OSKGamepadNavigator(this, input);
        this.layout = Signal.of(Objects.requireNonNull(initialLayout));
        this.layerId = Signal.of(initialLayout.defaultLayerId());
        focusable(false);
        semanticName("On-Screen Keyboard");
        style(s -> s.set(StyleKey.PADDING_INLINE, 6f).set(StyleKey.PADDING_BLOCK, 6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(palette().surfaceSubtle()))
                .bind(StyleKey.BORDER_COLOR, () -> isEPaper() ? palette().borderStrong() : palette().border())
                .borderWidth(1));
    }

    /// Exposes the keyboard container as a semantic group.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.GROUP;
    }

    /// Creates a standalone keyboard whose target defaults to the focused widget in its owning runtime.
    public static OSKKeyboardWidget create() {
        var holder = new OSKKeyboardWidget[1];
        var keyboard = new OSKKeyboardWidget(() -> {
            var self = holder[0];
            if (self == null || !self.isMounted()) {
                return null;
            }
            var focus = self.runtime().focusManager().currentFocus();
            return focus != null && focus.widget() instanceof TextInputClient client ? client : null;
        });
        holder[0] = keyboard;
        return keyboard;
    }

    /// Sets the callback invoked when the dismiss key is pressed.
    public OSKKeyboardWidget onDismiss(Runnable callback) {
        checkMutation();
        input.onDismiss(callback);
        return this;
    }

    /// Replaces the installed input method engines (empty list reverts to {@link DirectOSKInputMethod#INSTANCE}).
    public OSKKeyboardWidget inputMethods(List<OSKInputMethodEngine> nextEngines) {
        checkMutation();
        input.inputMethods(nextEngines);
        return this;
    }

    /// Switches the active keyboard layout and resets layer/cursor/shift state.
    public OSKKeyboardWidget setLayout(OSKLayout nextLayout) {
        checkMutation();
        Objects.requireNonNull(nextLayout);
        if (layout.peek().equals(nextLayout)) {
            return this;
        }
        layout.set(nextLayout);
        layerId.set(nextLayout.defaultLayerId());
        input.resetModifiers();
        gamepad.reset();
        return this;
    }

    /// Selects an existing layer and resets the virtual cursor.
    void switchLayer(String id) {
        layerId.set(id);
        gamepad.reset();
    }

    /// Returns the virtual cursor to the keys after composition ends.
    void clearCandidateCursor() {
        gamepad.clearCandidateCursor();
    }

    /// Currently active layout.
    public OSKLayout layout() { return layout.peek(); }

    /// Currently active layer identifier.
    public String activeLayerId() { return layerId.peek(); }

    /// Currently active input method engine.
    public OSKInputMethodEngine activeEngine() {
        return input.activeEngine();
    }

    /// Reactive current preedit string.
    public ReadableSignal<String> preedit() { return input.preedit; }

    /// Reactive candidate list emitted by the active input method engine.
    public ReadableSignal<@Unmodifiable List<String>> candidates() { return input.candidates; }

    /// Whether shift (one-shot or caps lock) is currently engaged.
    public ReadableBooleanSignal isShifted() { return input.shifted; }

    /// Whether caps lock is currently engaged.
    public ReadableBooleanSignal isCapsLocked() { return input.capsLocked; }

    /// Current gamepad virtual cursor row.
    public int cursorRow() { return gamepad.cursorRow(); }

    /// Current gamepad virtual cursor column.
    public int cursorCol() { return gamepad.cursorCol(); }

    /// Current highlighted IME candidate index, or {@code -1} when the cursor is on the keycap matrix.
    public int candidateCursor() { return gamepad.candidateCursor(); }

    /// Activates the visual gamepad highlight cursor on the keycap matrix without stealing UI focus.
    public void activateGamepadCursor() {
        gamepad.activateGamepadCursor();
    }

    /// Handles a gamepad, remote, or rotary navigation event while the OSK is visible.
    /// Returns {@code true} when the event is consumed by the keyboard.
    public boolean handleGamepadNavigation(UINavigationEvent event) {
        return gamepad.handleGamepadNavigation(event);
    }

    /// Moves the virtual gamepad keycap cursor within the active layer without stealing real UI focus.
    public void moveCursor(int dRow, int dCol) {
        gamepad.moveCursor(dRow, dCol);
    }

    /// Activates the keycap currently highlighted by the virtual gamepad cursor.
    public void activateSelectedKey() {
        gamepad.activateSelectedKey();
    }

    /// Activates the supplied key specification immediately without changing keyboard focus.
    public void pressKey(OSKKeySpec spec) {
        input.pressKey(spec);
    }

    /// Selects and commits the candidate at {@code candidateIndex} from the active IME engine.
    public void selectCandidate(int candidateIndex) {
        input.selectCandidate(candidateIndex);
    }

    /// Clears pending preedit/candidates and resets the active input method engine.
    public void resetComposition() {
        input.resetComposition();
    }

    /// Cleans up matrix references on unmount.
    @Override protected void onUnmount() {
        gamepad.detach();
        activeSpecs = Map.of();
        super.onUnmount();
    }

    /// Tracks gamepad cursor highlight updates reactively while mounted.
    @Override protected void onMount() {
        super.onMount();
        watchPaint(gamepad::watchHighlight);
    }

    /// Resolves the currently active layer spec, falling back to the layout default.
    OSKLayerSpec currentLayer() {
        @Nullable var layer = layout.peek().layer(layerId.peek());
        return layer != null ? layer : layout.peek().defaultLayer();
    }

    /// Active theme snapshot.
    private Theme theme() { return Theme.from(environment()); }

    /// Active theme palette.
    private ThemePalette palette() { return theme().palette(); }

    /// Whether the surface targets an e-paper medium requiring crisp borders and zero shadows.
    private boolean isEPaper() { return environment().get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER; }

    /// Builds the optional candidate bar and single {@link ButtonMatrixWidget} key grid.
    @Override protected Widget build(BuildContext cx) {
        var candidateStrip = SwitchWidget.of(
                input.candidates,
                list -> {
                    if (list.isEmpty()) {
                        gamepad.attachCandidateStrip(null, 0);
                        return BoxWidget.create();
                    }
                    return buildCandidateBar(list);
                }
        );
        var grid = SwitchWidget.of(
                Signal.computed(() -> {
                    var active = layout.get();
                    var id = layerId.get();
                    @Nullable var layer = active.layer(id);
                    return new MatrixState(layer != null ? layer : active.defaultLayer(), input.shifted.get());
                }),
                this::buildLayerMatrix
        );
        return FlexWidget.create(FlexDirection.BLOCK).gap(4).children(candidateStrip, grid);
    }

    /// Builds the clickable horizontal candidate strip backed by a single-row {@link ButtonMatrixWidget}.
    private Widget buildCandidateBar(@Unmodifiable List<String> list) {
        var preeditLabel = TextWidget.bind(input.preedit::get);
        preeditLabel.focusable(false);
        preeditLabel.style(s -> s.set(StyleKey.PADDING_BLOCK, 4f).set(StyleKey.PADDING_INLINE, 6f)
                .bind(StyleKey.FONT_SIZE, () -> theme().metrics().fontSm())
                .bind(StyleKey.FOREGROUND, () -> palette().accent()));
        var cells = new ArrayList<ButtonMatrixCell>(list.size());
        for (int i = 0; i < list.size(); i++) {
            String word = list.get(i);
            cells.add(ButtonMatrixCell.of("cand_" + i, word).accessibleName(word));
        }
        var strip = ButtonMatrixWidget.of(List.of(ButtonMatrixRow.of(cells)))
                .style(ButtonMatrixStyle.SEPARATED)
                .size(ControlSize.S)
                .gaps(4f, 4f)
                .focusOnPress(false)
                .slideSelection(false)
                .onActivate(id -> {
                    if (id.startsWith("cand_")) {
                        selectCandidate(Integer.parseInt(id.substring(5)));
                    }
                });
        strip.focusable(false);
        gamepad.attachCandidateStrip(strip, list.size());
        var row = FlexWidget.create(FlexDirection.INLINE).gap(4).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(preeditLabel, FlexLayoutData.grow(1f).applyTo(strip));
        row.focusable(false);
        return row;
    }

    /// Maps one {@link OSKLayerSpec} onto a single {@link ButtonMatrixWidget} with weighted cells,
    /// built-in hold-to-repeat, checked modifier keys, and non-focus-stealing activation.
    private Widget buildLayerMatrix(MatrixState state) {
        var layer = state.layer();
        boolean isShifted = state.shifted();
        var specMap = new HashMap<String, OSKKeySpec>();
        var matrixRows = new ArrayList<ButtonMatrixRow>(layer.rows().size());
        var shiftIds = new ArrayList<String>();
        var capsIds = new ArrayList<String>();
        var rows = layer.rows();
        for (int r = 0; r < rows.size(); r++) {
            var keys = rows.get(r).keys();
            var cells = new ArrayList<ButtonMatrixCell>(keys.size());
            for (int c = 0; c < keys.size(); c++) {
                var spec = keys.get(c);
                String id = OSKGamepadNavigator.cellId(r, c);
                specMap.put(id, spec);
                boolean isShift = spec.action() == OSKKeyAction.SHIFT;
                boolean isCaps = spec.action() == OSKKeyAction.CAPS_LOCK;
                if (isShift) shiftIds.add(id);
                if (isCaps) capsIds.add(id);
                var cell = ButtonMatrixCell.of(id, spec.effectiveLabel(isShifted))
                        .weight(spec.widthWeight())
                        .repeatable(spec.repeatable())
                        .checkable(isShift || isCaps)
                        .accessibleName(spec.accessibleName(isShifted));
                if (spec.action() == OSKKeyAction.ENTER) {
                    cell = cell.variant(ControlVariant.ACCENT);
                }
                cells.add(cell);
            }
            matrixRows.add(ButtonMatrixRow.of(cells));
        }
        var checkedIds = Signal.computed(() -> {
            var active = new HashSet<String>();
            if (input.shifted.get()) active.addAll(shiftIds);
            if (input.capsLocked.get()) active.addAll(capsIds);
            return Set.copyOf(active);
        });
        var matrix = ButtonMatrixWidget.of(matrixRows)
                .style(ButtonMatrixStyle.SEPARATED)
                .selectionMode(ButtonMatrixSelectionMode.NONE)
                .size(ControlSize.M)
                .gaps(4f, 4f)
                .focusOnPress(false)
                .slideSelection(false)
                .checkedIds(checkedIds, ignored -> {})
                .onActivate(id -> {
                    @Nullable var spec = activeSpecs.get(id);
                    if (spec != null) pressKey(spec);
                });
        matrix.focusable(false);
        activeSpecs = specMap;
        gamepad.attachMatrix(matrix);
        return matrix;
    }
}
