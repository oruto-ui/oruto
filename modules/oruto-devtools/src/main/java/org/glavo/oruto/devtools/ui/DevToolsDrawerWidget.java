package org.glavo.oruto.devtools.ui;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleCandidateTrace;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleOrigin;
import org.glavo.oruto.core.style.StylePropertyTrace;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.devtools.HardwareSimulationPreset;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.core.style.StyleKey.*;

/// A docked inspector. Live rows are projected at paint time without scheduling another frame.
@NotNullByDefault
public final class DevToolsDrawerWidget extends ContainerWidget implements OverlayPainter {
    /// Session shared by controls and diagnostics.
    private final DevToolsSession session;
    /// Navigation buttons in inspector page order.
    private final @Unmodifiable List<ActionButtonWidget> tabs;
    /// Toolbar toggle buttons updated in place.
    private final ActionButtonWidget pickButton;
    /// Dirty-flash toolbar toggle button.
    private final ActionButtonWidget flashButton;
    /// Performance-HUD toolbar toggle button.
    private final ActionButtonWidget hudButton;
    /// Optional lazily constructed Events tab panel.
    private @Nullable DevToolsEventsPanel eventsPanel;
    /// Optional lazily constructed Styles tab rows view.
    private @Nullable Rows styleRows;
    /// Optional Styles tab "Overridden only" toggle button.
    private @Nullable ActionButtonWidget overriddenOnlyButton;
    /// Optional Styles tab "Non-default only" toggle button.
    private @Nullable ActionButtonWidget nonDefaultOnlyButton;

    /// Creates the panel in its own environment, independent of app simulation.
    public DevToolsDrawerWidget(DevToolsSession session) {
        this.session = session;
        hitTestPolicy(HitTestPolicy.OPAQUE);
        style(s -> s.bind(BACKGROUND, () -> Brush.solid(Theme.from(environment()).palette().surface())));
        pickButton = button("Pick", () -> session.setPickerActive(!session.isPickerActive()));
        flashButton = button("Flash", () -> session.setDirtyFlashEnabled(!session.isDirtyFlashEnabled()));
        hudButton = button("HUD", () -> session.setHudVisible(!session.isHudVisible()));
        var toolbar = row(pickButton, flashButton, hudButton,
                button("Reload", session::triggerHotRemount), button("Close", () -> session.setOpen(false)));
        tabs = List.of(tab(0, "Tree"), tab(1, "Styles"), tab(2, "Signals"), tab(3, "Simulate"), tab(4, "Events"));
        children(toolbar, row(tabs.toArray(Widget[]::new)),
                SwitchWidget.keepAlive(session.state().activeTab(), this::buildPage));
        refresh();
    }

    /// Updates visual active state on toolbar toggles without rebuilding the page.
    private void syncToggles() {
        applyToggle(pickButton, session.isPickerActive());
        applyToggle(flashButton, session.isDirtyFlashEnabled());
        applyToggle(hudButton, session.isHudVisible());
        if (session.activeTab() == 3) syncSimulators();
        if (eventsPanel != null) eventsPanel.syncControls();
        if (overriddenOnlyButton != null) {
            applyToggle(overriddenOnlyButton, session.state().styleOverriddenOnly().peek());
        }
        if (nonDefaultOnlyButton != null) {
            applyToggle(nonDefaultOnlyButton, session.state().styleNonDefaultOnly().peek());
        }
    }

    /// Marks the virtualized Events tab dirty for a live repaint.
    public void markEventsDirty() {
        if (eventsPanel != null) eventsPanel.markRowsDirty();
    }

    /// Resets scroll state and marks the virtualized Events tab dirty after clearing traces.
    public void resetAndMarkEventsDirty() {
        if (eventsPanel != null) eventsPanel.resetAndMarkRowsDirty();
    }

    /// Marks the Styles tab cascade list dirty after filter or selection changes.
    public void markStylesDirty() {
        if (styleRows != null) styleRows.markDirty(DirtyDomain.PAINT);
    }

    /// Pairs simulator buttons with live predicates for active-state styling.
    private final ArrayList<Map.Entry<ActionButtonWidget, java.util.function.BooleanSupplier>> simButtons = new ArrayList<>();

    /// Creates a simulator toggle button whose fill reflects the live application environment.
    private ActionButtonWidget simButton(String label, Runnable action, java.util.function.BooleanSupplier active) {
        var btn = ActionButtonWidget.of(label, () -> {
            action.run();
            syncSimulators();
        }).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        simButtons.add(Map.entry(btn, active));
        applyToggle(btn, active.getAsBoolean());
        return btn;
    }

    /// Refreshes active styling for all simulator toggle buttons on the current page.
    private void syncSimulators() {
        for (var entry : simButtons) applyToggle(entry.getKey(), entry.getValue().getAsBoolean());
    }

    /// Switches a button between quiet and filled accent appearance.
    private static void applyToggle(ActionButtonWidget button, boolean active) {
        button.variant(active ? ControlVariant.ACCENT : ControlVariant.PRIMARY)
                .controlStyle(active ? ControlStyle.FILL : ControlStyle.QUIET);
    }

    /// Draws the drawer's left divider edge.
    @Override public void paintOverlay(Canvas canvas, Rect area) {
        var palette = Theme.from(environment()).palette();
        canvas.fillRect(new Rect(0, 0, 1, area.height()), Brush.solid(palette.borderSubtle()));
    }

    /// Refreshes button states without recreating the inspector pages.
    public void refresh() {
        syncToggles();
        for (int i = 0; i < tabs.size(); i++) applyToggle(tabs.get(i), session.activeTab() == i);
    }

    /// Builds each page on first visit. Hidden pages retain their scroll offsets.
    private Widget buildPage(int page) {
        if (page == 3) {
            simButtons.clear();
            return simulators();
        }
        if (page == 4) {
            eventsPanel = new DevToolsEventsPanel(session);
            return eventsPanel;
        }
        var rows = new Rows(page);
        if (page == 1) {
            styleRows = rows;
            var search = TextInput.of(session.state().styleFilterQuery().peek())
                    .placeholder("Filter style keys...")
                    .onChange(session::setStyleFilterQuery);
            overriddenOnlyButton = button("Overridden",
                    () -> session.setStyleOverriddenOnly(!session.state().styleOverriddenOnly().peek()));
            nonDefaultOnlyButton = button("Non-default",
                    () -> session.setStyleNonDefaultOnly(!session.state().styleNonDefaultOnly().peek()));
            applyToggle(overriddenOnlyButton, session.state().styleOverriddenOnly().peek());
            applyToggle(nonDefaultOnlyButton, session.state().styleNonDefaultOnly().peek());
            var filterRow = row(search, overriddenOnlyButton, nonDefaultOnlyButton);
            return ColumnWidget.create().gap(4).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(filterRow, FlexLayoutData.grow(1).applyTo(rows));
        }
        if (page != 2) return rows;
        var clear = row(button("Clear", () -> {
            session.telemetry().clear();
            rows.resetScrollWidth();
            rows.markDirty(DirtyDomain.PAINT);
        }));
        return ColumnWidget.create().gap(6).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(clear, FlexLayoutData.grow(1).applyTo(rows));
    }

    /// Compact command with an accessible label.
    private static ActionButtonWidget button(String label, Runnable action) {
        return ActionButtonWidget.of(label, action).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
    }

    /// Compact non-focusable button used by virtual input injectors so clicks never steal app focus.
    private static ActionButtonWidget nonFocusableButton(String label, Runnable action) {
        var btn = ActionButtonWidget.of(label, action).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
        btn.focusable(false);
        return btn;
    }

    /// Selects a retained inspector page.
    private ActionButtonWidget tab(int index, String label) {
        return button(label, () -> session.setActiveTab(index));
    }

    /// Distributes actions across a single row.
    private static Widget row(Widget... items) {
        for (var item : items) FlexLayoutData.grow(1).applyTo(item);
        return RowWidget.create().gap(2).children(items);
    }

    /// Overrides both axes as one preset.
    private void axes(TextDirection direction, WritingMode mode) {
        session.setTextDirectionOverride(direction);
        session.setWritingModeOverride(mode);
    }

    /// Scrollable commands for small windows.
    private Widget simulators() {
        var list = ColumnWidget.create().gap(8).children(
                row(simButton("Native", session::clearHardwareSimulation,
                                () -> session.activePreset() == null && session.effectiveSimulatedViewport() == null),
                        simButton(HardwareSimulationPreset.EMBEDDED_320X240_ROTARY.label(),
                                () -> session.applyHardwarePreset(HardwareSimulationPreset.EMBEDDED_320X240_ROTARY),
                                () -> session.activePreset() == HardwareSimulationPreset.EMBEDDED_320X240_ROTARY),
                        simButton(HardwareSimulationPreset.E_PAPER_400X300.label(),
                                () -> session.applyHardwarePreset(HardwareSimulationPreset.E_PAPER_400X300),
                                () -> session.activePreset() == HardwareSimulationPreset.E_PAPER_400X300)),
                row(simButton(HardwareSimulationPreset.OLED_128X64_I1.label(),
                                () -> session.applyHardwarePreset(HardwareSimulationPreset.OLED_128X64_I1),
                                () -> session.activePreset() == HardwareSimulationPreset.OLED_128X64_I1),
                        simButton(HardwareSimulationPreset.E_PAPER_400X300_I4.label(),
                                () -> session.applyHardwarePreset(HardwareSimulationPreset.E_PAPER_400X300_I4),
                                () -> session.activePreset() == HardwareSimulationPreset.E_PAPER_400X300_I4)),
                row(simButton(HardwareSimulationPreset.HANDHELD_720P_GAMEPAD.label(),
                                () -> session.applyHardwarePreset(HardwareSimulationPreset.HANDHELD_720P_GAMEPAD),
                                () -> session.activePreset() == HardwareSimulationPreset.HANDHELD_720P_GAMEPAD),
                        simButton(HardwareSimulationPreset.PORTRAIT_90_TOUCH.label(),
                                () -> session.applyHardwarePreset(HardwareSimulationPreset.PORTRAIT_90_TOUCH),
                                () -> session.activePreset() == HardwareSimulationPreset.PORTRAIT_90_TOUCH),
                        simButton(HardwareSimulationPreset.TV_REMOTE_OVERSCAN.label(),
                                () -> session.applyHardwarePreset(HardwareSimulationPreset.TV_REMOTE_OVERSCAN),
                                () -> session.activePreset() == HardwareSimulationPreset.TV_REMOTE_OVERSCAN)),
                row(simButton("STD", () -> session.setDisplayMediumOverride(DisplayMedium.STANDARD),
                                () -> session.displayMediumOverride() == DisplayMedium.STANDARD),
                        simButton("OLED", () -> session.setDisplayMediumOverride(DisplayMedium.OLED),
                                () -> session.displayMediumOverride() == DisplayMedium.OLED),
                        simButton("E-Ink", () -> session.setDisplayMediumOverride(DisplayMedium.E_PAPER),
                                () -> session.displayMediumOverride() == DisplayMedium.E_PAPER)),
                row(simButton("0°", () -> session.setRotationOverride(SurfaceRotation.DEGREES_0),
                                () -> session.rotationOverride() == SurfaceRotation.DEGREES_0),
                        simButton("90°", () -> session.setRotationOverride(SurfaceRotation.DEGREES_90),
                                () -> session.rotationOverride() == SurfaceRotation.DEGREES_90),
                        simButton("180°", () -> session.setRotationOverride(SurfaceRotation.DEGREES_180),
                                () -> session.rotationOverride() == SurfaceRotation.DEGREES_180),
                        simButton("270°", () -> session.setRotationOverride(SurfaceRotation.DEGREES_270),
                                () -> session.rotationOverride() == SurfaceRotation.DEGREES_270)),
                row(simButton("Key/Mouse", () -> session.setInputModalityOverride(InputModality.MOUSE_KEYBOARD),
                                () -> session.inputModalityOverride() == InputModality.MOUSE_KEYBOARD),
                        simButton("Touch", () -> session.setInputModalityOverride(InputModality.TOUCH),
                                () -> session.inputModalityOverride() == InputModality.TOUCH),
                        simButton("Gamepad", () -> session.setInputModalityOverride(InputModality.GAMEPAD),
                                () -> session.inputModalityOverride() == InputModality.GAMEPAD)),
                row(nonFocusableButton("↺ -1", () -> session.injectRotaryStep(-1)),
                        nonFocusableButton("↻ +1", () -> session.injectRotaryStep(1)),
                        nonFocusableButton("Confirm", session::injectRotaryConfirm),
                        nonFocusableButton("Cancel", session::injectRotaryCancel)),
                row(nonFocusableButton("←", () -> session.injectNavigation(UINavigationAction.LEFT, session.activeControllerKind())),
                        nonFocusableButton("↑", () -> session.injectNavigation(UINavigationAction.UP, session.activeControllerKind())),
                        nonFocusableButton("↓", () -> session.injectNavigation(UINavigationAction.DOWN, session.activeControllerKind())),
                        nonFocusableButton("→", () -> session.injectNavigation(UINavigationAction.RIGHT, session.activeControllerKind()))),
                row(simButton("LTR", () -> axes(TextDirection.LTR, WritingMode.HORIZONTAL_TB),
                                () -> session.appRoot().environment().get(Environment.TEXT_DIRECTION) == TextDirection.LTR
                                        && session.appRoot().environment().get(Environment.WRITING_MODE) == WritingMode.HORIZONTAL_TB),
                        simButton("RTL", () -> axes(TextDirection.RTL, WritingMode.HORIZONTAL_TB),
                                () -> session.appRoot().environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL
                                        && session.appRoot().environment().get(Environment.WRITING_MODE) == WritingMode.HORIZONTAL_TB),
                        simButton("Vertical LR", () -> axes(TextDirection.LTR, WritingMode.VERTICAL_LR),
                                () -> session.appRoot().environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_LR)),
                row(simButton("High contrast", () -> session.setHighContrastOverride(
                                !session.appRoot().environment().get(Environment.HIGH_CONTRAST)),
                                () -> session.appRoot().environment().get(Environment.HIGH_CONTRAST)),
                        simButton("Reduced motion", () -> session.setReducedMotionOverride(
                                !session.appRoot().environment().get(Environment.REDUCED_MOTION)),
                                () -> session.appRoot().environment().get(Environment.REDUCED_MOTION)),
                        simButton("Simulate Soft Keyboard",
                                () -> session.setSoftKeyboardSimulated(!session.isSoftKeyboardSimulated()),
                                session::isSoftKeyboardSimulated)),
                row(simButton("Overdraw", () -> session.setOverdrawEnabled(!session.isOverdrawEnabled()),
                                session::isOverdrawEnabled),
                        simButton("Layers", () -> session.setLayerBoundsEnabled(!session.isLayerBoundsEnabled()),
                                session::isLayerBoundsEnabled)),
                row(button("Time 1x", () -> session.setTimeScale(1)),
                        button("Time 0.25x", () -> session.setTimeScale(.25f)),
                        button("Time 0.1x", () -> session.setTimeScale(.1f))),
                row(button("Delay 0 ms", () -> session.setSimulatedDelayMillis(0)),
                        button("50 ms", () -> session.setSimulatedDelayMillis(50)),
                        button("150 ms", () -> session.setSimulatedDelayMillis(150))),
                row(button("Restore defaults", () -> {
                    session.clearHardwareSimulation();
                    session.setTextDirectionOverride(null);
                    session.setWritingModeOverride(null);
                    session.setTimeScale(1);
                    syncSimulators();
                })),
                row(button("Hibernate / Resume", session::hibernateAndResume),
                        button("Hot remount", session::triggerHotRemount)),
                org.glavo.oruto.core.widgets.BoxWidget.create().height(100).child(new Rows(3)));
        list.hitTestPolicy(HitTestPolicy.OPAQUE);
        var scroll = ScrollViewWidget.of(list).fitWidth(true);
        scroll.hitTestPolicy(HitTestPolicy.OPAQUE);
        scroll.onPointer(EventPhase.CAPTURING, route -> {
            if (route.event().action() == PointerAction.SCROLL && scroll.layoutGeometry() != null
                    && list.layoutGeometry() != null) {
                var extent = scroll.layoutGeometry().metrics();
                var content = list.layoutGeometry().snappedLogicalBounds();
                scroll.scrollTo(
                        Math.clamp(scroll.scrollX() + route.event().scrollDeltaX(), 0, Math.max(0, content.width() - extent.width())),
                        Math.clamp(scroll.scrollY() + route.event().scrollDeltaY(), 0, Math.max(0, content.height() - extent.height())));
                route.preventDefault();
                route.stopPropagation();
            }
        });
        return scroll;
    }

    /// Keeps the toolbar in view while the page scrolls.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float width = limits.maxWidth(), height = limits.maxHeight();
        float y = 8;
        for (var item : children()) {
            boolean last = item == children().getLast();
            float h = Math.max(0, height - y - 8);
            cx.layout(item, BoxConstraints.tightFor(Math.max(0, width - 16), last ? h : Math.min(32, h)), false);
            cx.place(item, 8, y);
            y += 38;
        }
        return LayoutMetrics.of(width, height);
    }

    /// Built-in style tokens have identity semantics.
    private static final @Unmodifiable Map<StyleKey<?>, String> NAMES = Map.ofEntries(
            Map.entry(BACKGROUND, "Background"), Map.entry(FOREGROUND, "Foreground"), Map.entry(CURSOR, "Cursor"),
            Map.entry(OPACITY, "Opacity"), Map.entry(CORNER_RADII, "Corners"), Map.entry(BORDER_WIDTH, "Border width"),
            Map.entry(BORDER_COLOR, "Border color"), Map.entry(SHADOW, "Shadow"), Map.entry(PADDING_INLINE, "Inline padding"),
            Map.entry(PADDING_BLOCK, "Block padding"), Map.entry(GAP, "Gap"), Map.entry(FONT_SIZE, "Font size"));

    /// A single diagnostic line. Row descriptions never retain application instances between frames.
    @NotNullByDefault
    private record Line(String text, @Nullable Widget target, int indent, boolean accent,
                        String badge, @Nullable Color badgeColor, boolean struck) {
        /// Convenience constructor for plain tree, signal, and simulator rows.
        Line(String text, @Nullable Widget target, int indent, boolean accent) {
            this(text, target, indent, accent, "", null, false);
        }
    }

    /// Scrollable projection that shapes only the visible rows.
    @NotNullByDefault
    private final class Rows extends Widget implements OverlayPainter {
        /// Row pitch in logical units.
        private static final int PITCH = 21;
        /// Fixed for this page's lifetime.
        private final int tab;
        /// Scroll offsets.
        private float x, y;
        /// Content extent at last paint.
        private float width, height;
        /// Shaped rows are reused when a neighboring animation invalidates the scene.
        private final LinkedHashMap<String, TextLayoutResult> layouts = new LinkedHashMap<>(64, .75f, true);
        /// Font environment for cached rows.
        private @Nullable Environment fonts;

        /// Resets cached horizontal scroll extent after clearing rows.
        void resetScrollWidth() {
            width = 0;
            x = 0;
            y = 0;
        }

        /// Handles selection without mounting an interactive control for each node.
        Rows(int tab) {
            this.tab = tab;
            hitTestPolicy(HitTestPolicy.OPAQUE);
            onPointer(EventPhase.AT_TARGET, route -> {
                var e = route.event();
                var box = Objects.requireNonNull(layoutGeometry()).snappedLogicalBounds();
                if (e.action() == PointerAction.SCROLL) {
                    boolean horizontal = (e.modifiersMask() & KeyEvent.SHIFT) != 0 && e.scrollDeltaX() == 0;
                    x = Math.clamp(x + (horizontal ? e.scrollDeltaY() : e.scrollDeltaX()), 0, Math.max(0, width - box.width()));
                    if (!horizontal) y = Math.clamp(y + e.scrollDeltaY(), 0, Math.max(0, height - box.height()));
                    markDirty(DirtyDomain.PAINT);
                    route.preventDefault();
                    route.stopPropagation();
                } else if (e.action() == PointerAction.DOWN && tab == 0) {
                    float localY = e.y() - box.y();
                    if (localY < 0f) return;
                    int index = (int) ((localY + y) / PITCH);
                    var rows = project();
                    if (index >= 0 && index < rows.size()) {
                        @Nullable Widget target = rows.get(index).target();
                        if (target != null) session.select(target);
                    }
                }
            });
        }

        /// Retains scroll position across application commits.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            var rows = project();
            var palette = Theme.from(environment()).palette();
            var localEnv = environment();
            var fontEnv = localEnv.containsLocal(org.glavo.oruto.core.widgets.TextWidget.FONTS)
                    ? localEnv : session.appRoot().environment();
            if (fonts != fontEnv) {
                layouts.clear();
                fonts = fontEnv;
            }
            height = rows.size() * PITCH;
            y = Math.min(y, Math.max(0, height - area.height()));
            int first = (int) (y / PITCH);
            int visibleRows = Math.max(1, (int) Math.ceil(area.height() / PITCH) + 2);
            int cacheCap = Math.max(256, visibleRows * 2);
            float maxWidth = 0;
            for (int i = first; i < rows.size() && i * PITCH - y < area.height(); i++) {
                var line = rows.get(i);
                @Nullable var layout = layouts.computeIfAbsent(line.text(), label -> DevToolsOverlayPainter.shape(fontEnv, label));
                if (!line.badge().isEmpty()) {
                    layouts.computeIfAbsent(line.badge(), label -> DevToolsOverlayPainter.shape(fontEnv, label));
                }
                while (layouts.size() > cacheCap) layouts.pollFirstEntry();
                if (layout != null) maxWidth = Math.max(maxWidth, layout.extent().width() + 12 + line.indent());
            }
            width = maxWidth;
            x = Math.min(x, Math.max(0, width - area.width()));
            for (int i = first; i < rows.size() && i * PITCH - y < area.height(); i++) {
                var line = rows.get(i);
                float top = i * PITCH - y;
                if (line.accent()) canvas.fillRect(new Rect(0, top, area.width(), PITCH), Brush.solid(palette.surfaceSubtle()));
                @Nullable var layout = layouts.get(line.text());
                if (layout != null) {
                    Color ink = line.struck() ? palette.textDisabled()
                            : (line.accent() ? palette.accent() : palette.textPrimary());
                    float textX = line.indent() + 6 - x;
                    canvas.drawGlyphRuns(layout.glyphRuns(), textX, top + 3, Brush.solid(ink));
                    if (line.struck() && layout.extent().width() > 0) {
                        float strikeY = top + 10.5f;
                        canvas.fillRect(new Rect(textX, strikeY, layout.extent().width(), 1f),
                                Brush.solid(palette.textDisabled()));
                    }
                }
                if (!line.badge().isEmpty() && line.badgeColor() != null) {
                    @Nullable var badgeLayout = layouts.get(line.badge());
                    if (badgeLayout != null) {
                        float bw = badgeLayout.extent().width() + 10;
                        float bx = Math.max(6, area.width() - bw - 6);
                        Color bc = line.badgeColor();
                        canvas.fillRoundedRect(RoundedRect.of(bx, top + 2, bw, PITCH - 4, 4),
                                Brush.solid(new Color(bc.space(), bc.c0(), bc.c1(), bc.c2(), 0.18f)));
                        canvas.drawGlyphRuns(badgeLayout.glyphRuns(), bx + 5, top + 3,
                                Brush.solid(line.badgeColor()));
                    }
                }
            }
            if (height > area.height() && area.width() > 3) {
                float fraction = area.height() / height;
                canvas.fillRect(new Rect(area.width() - 3, y * fraction, 3, area.height() * fraction),
                        Brush.solid(palette.borderStrong()));
            }
        }

        /// Selects a diagnostic representation without mutating the inspected tree.
        private ArrayList<Line> project() {
            var rows = new ArrayList<Line>();
            @Nullable var selected = session.selected();
            if (tab == 2) {
                history(rows);
            } else if (tab == 3) {
                var env = session.appRoot().environment();
                rows.add(title("Picker " + session.isPickerActive() + "   Flash " + session.isDirtyFlashEnabled()
                        + "   HUD " + session.isHudVisible()));
                rows.add(title("Reloads " + session.reload().reloadCount() + "    " + env.get(Environment.TEXT_DIRECTION)
                        + "    " + env.get(Environment.WRITING_MODE)));
                rows.add(line("Contrast " + env.get(Environment.HIGH_CONTRAST) + "    Reduced motion " + env.get(Environment.REDUCED_MOTION)));
            } else {
                if (selected != null) {
                    rows.add(title(selected.getClass().getSimpleName() + "#" + selected.nodeId()
                            + (selected.semanticRole() == null ? "" : "   " + selected.semanticRole())));
                    if (tab == 0) {
                        rows.add(line(String.valueOf(selected.mountId())));
                        @Nullable var limits = selected.lastLayoutConstraints();
                        if (limits != null) rows.add(line("Width " + limits.minWidth() + ".." + limits.maxWidth()
                                + "    Height " + limits.minHeight() + ".." + limits.maxHeight()));
                        @Nullable var geometry = selected.layoutGeometry();
                        if (geometry != null) {
                            var bounds = geometry.snappedLogicalBounds();
                            rows.add(line("Origin " + bounds.x() + ", " + bounds.y() + "    Size " + bounds.width() + " x " + bounds.height()));
                            rows.add(line("Relayout " + geometry.relayoutBoundary()));
                            rows.add(line("Baselines " + geometry.metrics().alphabeticBaseline() + " / " + geometry.metrics().centralBaseline()));
                        }
                    } else styles(rows, selected);
                } else rows.add(title("Pick an element or select a tree row"));
                if (tab == 0) tree(rows, session.appRoot(), 0, selected);
            }
            return rows;
        }

        /// Preorder traversal excludes the inspector's sibling branch.
        private void tree(ArrayList<Line> rows, Widget w, int depth, @Nullable Widget selected) {
            String label = w.getClass().getSimpleName() + "#" + w.nodeId()
                    + (w.testTag() == null ? "" : " [" + w.testTag() + "]")
                    + (w.semanticRole() == null ? "" : " " + w.semanticRole());
            rows.add(new Line(label, w, depth * 10, selected == w));
            for (var child : w.children()) tree(rows, child, depth + 1, selected);
        }

        /// Full style cascade, winning origin badges, overridden candidates, and enclosing ThemeScope metadata.
        private void styles(ArrayList<Line> rows, Widget target) {
            rows.add(line(describeThemeScope(target)));
            StringBuilder flags = new StringBuilder("State");
            for (var state : PseudoState.values()) if ((target.pseudoStateMask() & state.mask()) != 0) flags.append(' ').append(state);
            rows.add(line(flags.toString()));
            declarations(rows, target.inspectStyleCascade());
            for (var part : target.inspectPartStyleCascades().entrySet()) {
                rows.add(title("Part: " + part.getKey().name()));
                declarations(rows, part.getValue());
            }
        }

        /// Describes the nearest enclosing theme boundary and active tokens without reflection.
        private static String describeThemeScope(Widget target) {
            var env = target.environment();
            var theme = Theme.from(env);
            String scopeLabel = "root";
            for (@Nullable Widget w = target; w != null; w = w.parent()) {
                @Nullable Widget p = w.parent();
                if (p == null || w.environment().get(Theme.KEY) != p.environment().get(Theme.KEY)) {
                    scopeLabel = w.getClass().getSimpleName() + "#" + w.nodeId();
                    break;
                }
            }
            return "Theme " + theme.appearance() + " · " + theme.density()
                    + " · " + theme.getClass().getSimpleName()
                    + " · scope=" + scopeLabel
                    + (env.get(Environment.HIGH_CONTRAST) ? " · HC" : "")
                    + (!env.effectiveAnimationsEnabled() ? " · RM" : "");
        }

        /// Displays filtered cascade properties with origin badges and struck-through overridden rules.
        private void declarations(ArrayList<Line> rows, @Unmodifiable List<StylePropertyTrace> entries) {
            var palette = Theme.from(environment()).palette();
            String query = session.state().styleFilterQuery().peek().trim().toLowerCase(Locale.ROOT);
            boolean overriddenOnly = session.state().styleOverriddenOnly().peek();
            boolean nonDefaultOnly = session.state().styleNonDefaultOnly().peek();
            for (var entry : entries) {
                if (nonDefaultOnly && entry.winningOrigin() == StyleOrigin.DEFAULT) continue;
                boolean hasOverridden = entry.candidates().size() > 1;
                if (overriddenOnly && !hasOverridden) continue;
                String displayName = NAMES.getOrDefault(entry.key(), entry.keyName());
                if (!query.isEmpty()
                        && !displayName.toLowerCase(Locale.ROOT).contains(query)
                        && !entry.keyName().toLowerCase(Locale.ROOT).contains(query)
                        && !entry.resolvedValue().toLowerCase(Locale.ROOT).contains(query)) {
                    continue;
                }
                String header = displayName + (entry.animating() ? "   [animating]" : "");
                rows.add(new Line(header, null, 0, true,
                        entry.winningOrigin().name(), originColor(entry.winningOrigin(), palette), false));
                rows.add(line("Target   " + entry.resolvedValue()));
                if (!entry.presentedValue().equals(entry.resolvedValue())) {
                    rows.add(line("Shown    " + entry.presentedValue()));
                }
                for (StyleCandidateTrace candidate : entry.candidates()) {
                    if (candidate.winning()) continue;
                    String pseudo = candidate.matchedPseudoStates().isEmpty()
                            ? ""
                            : " " + candidate.matchedPseudoStates();
                    String dyn = candidate.dynamic() ? " dynamic" : "";
                    String label = "p=" + candidate.priority() + pseudo + dyn + "  " + candidate.valueSummary();
                    rows.add(new Line(label, null, 12, false,
                            candidate.origin().name(), originColor(candidate.origin(), palette), true));
                }
            }
        }

        /// Assigns a distinct readable color to each cascade origin badge.
        private static Color originColor(StyleOrigin origin, org.glavo.oruto.theme.ThemePalette palette) {
            return switch (origin) {
                case INLINE_OVERRIDE, APPLICATION -> palette.accent();
                case PART_SHEET -> palette.informative();
                case LOCAL_SHEET -> palette.positive();
                case THEME_SHEET -> palette.notice();
                case CONTROL_DEFAULT, INHERITED -> palette.textSecondary();
                case DEFAULT -> palette.textDisabled();
            };
        }

        /// Interleaves bounded telemetry snapshots in newest-first order.
        private void history(ArrayList<Line> rows) {
            @Nullable RenderGraphStats rgStats = session.telemetry().renderGraphStats();
            if (rgStats != null && rgStats.totalPasses() > 0) {
                rows.add(title(String.format(Locale.ROOT,
                        "RenderGraph  %d/%dp  %d culled  %d->%dt  saved %s",
                        rgStats.executedPasses(), rgStats.totalPasses(), rgStats.culledPasses(),
                        rgStats.transientTexturesRequested(), rgStats.physicalTexturesAllocated(),
                        formatBytes(rgStats.vramSavedBytes()))));
                if (!rgStats.passNames().isEmpty()) {
                    rows.add(line("Passes: " + String.join(" -> ", rgStats.passNames())));
                }
                for (String edge : rgStats.resourceEdges()) {
                    rows.add(line("Edge: " + edge));
                }
            }
            var writes = session.telemetry().signals();
            var frames = session.telemetry().frames();
            rows.add(title("Commit / present (us)    Damage    Rects    Tiles    Sync"));
            for (int i = 0; i < Math.max(writes.size(), frames.size()); i++) {
                if (i < frames.size()) {
                    var f = frames.get(i);
                    String stage = f.stageSummary();
                    String suffix = (stage.isEmpty() ? "" : "   " + stage)
                            + (f.transferRegions() > 0 ? "   " + f.transferRegions() + " reg" : "");
                    rows.add(line(String.format(Locale.ROOT, "#%d  0x%x   %d / %d   %.1f%%   %d   %d   %s%s", f.version(),
                            f.dirtyMask(), f.commitMicros(), f.presentMicros(), f.damageRatio() * 100,
                            f.damageRects(), f.tiles(), f.syncLabel(), suffix)));
                }
                if (i < writes.size()) {
                    var w = writes.get(i);
                    rows.add(title("Signal#" + w.sourceId() + (w.label() == null ? "" : " [" + w.label() + "]")
                            + " r" + w.revision() + " -> " + w.affectedObservers() + " observers"));
                }
            }
        }

        /// Formats a byte count concisely for DevTools telemetry rows.
        private static String formatBytes(long bytes) {
            if (bytes < 1024L) return bytes + " B";
            if (bytes < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KiB", bytes / 1024d);
            return String.format(Locale.ROOT, "%.2f MiB", bytes / (1024d * 1024d));
        }

        /// Plain diagnostic entry.
        private static Line line(String text) { return new Line(text, null, 0, false); }

        /// Highlighted diagnostic entry.
        private static Line title(String text) { return new Line(text, null, 0, true); }
    }
}
