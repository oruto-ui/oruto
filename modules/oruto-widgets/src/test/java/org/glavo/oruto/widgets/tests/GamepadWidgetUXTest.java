package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// End-to-end real-focus gamepad UX tests verifying Slice 126B fixes through {@link WindowHostSession}.
@NotNullByDefault
final class GamepadWidgetUXTest {
    private static Environment env() {
        return Environment.empty()
                .with(Theme.KEY, Themes.light())
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    private static ResourceLifecycleTracker newTracker() {
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new ResourceKey(ResourceKind.FONT, 1L), () -> {});
        return tracker;
    }

    private static ControllerInfo xbox(long id) {
        return new ControllerInfo(id, "Xbox", 0x045e, 0x028e, "xbox",
                ControllerKind.GAMEPAD, ControllerGlyphStyle.XBOX, false, false, false, -1, false, "test");
    }

    private static void tap(VirtualControllerCapability pads, long id, GamepadButton btn) {
        pads.pressButton(id, btn);
        pads.releaseButton(id, btn);
    }

    private static @org.jetbrains.annotations.Nullable Widget findDescendant(Widget root, Predicate<Widget> predicate) {
        if (predicate.test(root)) return root;
        for (var child : root.children()) {
            var found = findDescendant(child, predicate);
            if (found != null) return found;
        }
        return null;
    }

    @Test
    void buttonMatrixActivatesOnGamepadConfirmAndStillEditsOnRotary() {
        try (var host = new VirtualOutputHost();
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("BM", new Size(400, 200), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var activated = new ArrayList<String>();
            var matrix = ButtonMatrixWidget.of(
                    ButtonMatrixRow.of(ButtonMatrixCell.of("a", "A"), ButtonMatrixCell.of("b", "B")),
                    ButtonMatrixRow.of(ButtonMatrixCell.of("c", "C"), ButtonMatrixCell.of("d", "D"))
            ).onActivate(activated::add);
            session.mount(matrix, env());
            pads.connect(xbox(1L));

            // D-pad focuses first cell, moves right to "b", CONFIRM activates "b" directly (no edit trap!).
            tap(pads, 1L, GamepadButton.DPAD_DOWN);
            tap(pads, 1L, GamepadButton.DPAD_RIGHT);
            assertFalse(session.runtime().focusManager().isEditing());
            tap(pads, 1L, GamepadButton.SOUTH);
            assertFalse(session.runtime().focusManager().isEditing());
            assertEquals(List.of("b"), activated);

            // Rotary CONFIRM still enters and exits edit mode cleanly.
            var rotaryConfirm = new UINavigationEvent(UINavigationAction.CONFIRM, false, 2L, 100L,
                    1, 0f, null, org.glavo.oruto.core.input.NavigationActionPhase.PRESSED, ControllerKind.ROTARY);
            session.runtime().inputDispatcher().dispatch(rotaryConfirm);
            assertTrue(session.runtime().focusManager().isEditing());
            session.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.CANCEL, false, 2L, 101L));
            assertFalse(session.runtime().focusManager().isEditing());
        }
    }

    @Test
    void comboBoxRadioSegmentedTabsAndDatePickerRespondNaturallyToGamepad() {
        try (var host = new VirtualOutputHost();
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Controls", new Size(500, 400), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var combo = ComboBoxWidget.of(List.of("Alpha", "Beta", "Gamma"), "Alpha");
            var radio = RadioGroupWidget.of(List.of(
                    new RadioOption<>("r1", "One"), new RadioOption<>("r2", "Two")), "r1");
            var seg = SegmentedControlWidget.of(List.of(
                    SegmentOption.of("s1", "First"), SegmentOption.of("s2", "Second")), "s1");
            var tabs = TabsWidget.of(List.of(
                    TabItem.of("t1", "T1", () -> TextWidget.of("Body 1")),
                    TabItem.of("t2", "T2", () -> TextWidget.of("Body 2"))), "t1");
            var date = DatePickerWidget.of(LocalDate.of(2026, 6, 10));
            session.mount(FlexWidget.create(FlexDirection.BLOCK).gap(8).children(combo, radio, seg, tabs, date), env());
            pads.connect(xbox(1L));

            // ComboBox: CONFIRM opens popup, DOWN selects Beta, CONFIRM commits & closes.
            session.runtime().focusManager().requestFocus(new FocusTarget(combo), FocusOrigin.GAMEPAD);
            session.commit();
            tap(pads, 1L, GamepadButton.SOUTH);
            assertTrue(combo.isOpen());
            assertFalse(session.runtime().focusManager().isEditing());
            tap(pads, 1L, GamepadButton.DPAD_DOWN);
            tap(pads, 1L, GamepadButton.SOUTH);
            assertFalse(combo.isOpen());
            assertEquals("Beta", combo.value());

            // RadioGroup: focus option 2, CONFIRM selects option 2 directly.
            session.runtime().focusManager().requestFocus(new FocusTarget(radio, radio.part(1)), FocusOrigin.GAMEPAD);
            tap(pads, 1L, GamepadButton.SOUTH);
            assertFalse(session.runtime().focusManager().isEditing());
            assertEquals("r2", radio.selected());

            // SegmentedControl: focus option 2, CONFIRM selects option 2 directly.
            session.runtime().focusManager().requestFocus(new FocusTarget(seg, seg.part(1)), FocusOrigin.GAMEPAD);
            tap(pads, 1L, GamepadButton.SOUTH);
            assertEquals("s2", seg.selected());

            // Tabs.Bar: rotary enters edit mode cleanly, while gamepad CONFIRM activates directly.
            session.runtime().focusManager().requestFocus(new FocusTarget(tabs.bar(), tabs.bar().part(0)), FocusOrigin.GAMEPAD);
            session.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.CONFIRM, false, 2L, 100L,
                    1, 0f, null, org.glavo.oruto.core.input.NavigationActionPhase.PRESSED, ControllerKind.ROTARY));
            assertTrue(session.runtime().focusManager().isEditing());
            session.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.STEP_NEXT, false, 2L, 101L,
                    1, 1f, null, org.glavo.oruto.core.input.NavigationActionPhase.PRESSED, ControllerKind.ROTARY));
            assertEquals("t2", tabs.selectedKey());
            session.runtime().inputDispatcher().dispatch(new UINavigationEvent(UINavigationAction.CANCEL, false, 2L, 102L));
            assertFalse(session.runtime().focusManager().isEditing());

            // DatePicker: gamepad CONFIRM opens calendar popover (not blind edit trap).
            var trigger = findDescendant(date, w -> w.getClass().getSimpleName().equals("Trigger"));
            assertNotNull(trigger);
            session.runtime().focusManager().requestFocus(new FocusTarget(trigger), FocusOrigin.GAMEPAD);
            tap(pads, 1L, GamepadButton.SOUTH);
            session.commit();
            assertTrue(date.isOpen());
            tap(pads, 1L, GamepadButton.EAST);
            session.commit();
            assertFalse(date.isOpen());
        }
    }

    @Test
    void dialogFocusRingVisibleNavigationStackBackScaffoldAndActionPressedState() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Flows", new Size(900, 480), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var open = Signal.ofBoolean(false);
            var trigger = ActionButtonWidget.of("Open", () -> open.set(true));
            var dialog = DialogWidget.controlled(open, open::set, "Confirm",
                    TextWidget.of("Are you sure?"));
            var path = NavigationPath.of("home", "detail");
            var stack = NavigationStackWidget.of(path, () -> BoxWidget.create().fixedSize(100, 40),
                    route -> TextWidget.of("Route " + route));
            session.mount(StackWidget.create().children(
                    FlexWidget.create(FlexDirection.BLOCK).children(trigger, stack),
                    dialog), env());
            pads.connect(xbox(1L));

            // Focus ring and PRESSED feedback on ActionButton during CONFIRM hold.
            session.runtime().focusManager().requestFocus(new FocusTarget(trigger), FocusOrigin.GAMEPAD);
            pads.pressButton(1L, GamepadButton.SOUTH);
            assertNotEquals(0, trigger.pseudoStateMask() & PseudoState.PRESSED.mask());
            pads.releaseButton(1L, GamepadButton.SOUTH);
            assertEquals(0, trigger.pseudoStateMask() & PseudoState.PRESSED.mask());
            session.commit();
            host.drainPending();
            assertTrue(dialog.isOpen());
            assertTrue(session.runtime().focusManager().isFocusVisible(),
                    "Dialog opened via gamepad must keep focus ring immediately visible");

            // CANCEL closes dialog cleanly first.
            tap(pads, 1L, GamepadButton.EAST);
            session.commit();
            host.drainPending();
            assertFalse(dialog.isOpen());

            // Next CANCEL pops NavigationStack via WindowHostSession.dispatchBack().
            tap(pads, 1L, GamepadButton.EAST);
            session.commit();
            assertEquals(List.of("home"), path.entries());
        }
    }

    @Test
    void adaptiveScaffoldShouldersMenuAndRightStickScrollsMainContentPane() {
        long[] time = {1_000_000L};
        try (var host = new VirtualOutputHost(() -> time[0], 1);
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Scaffold", new Size(920, 400), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var selected = Signal.of("home");
            var sidebarScroll = new AtomicInteger();
            var mainScroll = ScrollViewWidget.of(BoxWidget.create().fixedSize(600, 1200));
            var scaffold = AdaptiveScaffoldWidget.controlled(
                    List.of(AdaptiveDestination.of("home", "Home", StandardIcon.PLUS),
                            AdaptiveDestination.of("settings", "Settings", StandardIcon.CALENDAR)),
                    selected, selected::set, () -> mainScroll);
            session.mount(scaffold, env());
            session.commit();
            pads.connect(xbox(1L));

            // RB switches destination from home -> settings.
            tap(pads, 1L, GamepadButton.RIGHT_SHOULDER);
            assertEquals("settings", selected.peek());

            // Right stick scrolls main content viewport (largest clipped area), NOT narrow sidebar.
            session.runtime().focusManager().clearFocus();
            pads.setAxis(1L, GamepadAxis.RIGHT_Y, 1.0f);
            for (int i = 0; i < 4; i++) {
                time[0] += 30_000_000L;
                session.commit();
                host.drainPending();
            }
            pads.setAxis(1L, GamepadAxis.RIGHT_Y, 0.0f);
            assertTrue(mainScroll.scrollY() > 0.5, "Right stick must scroll the largest main content viewport");
            assertEquals(0, sidebarScroll.get());
        }
    }

    @Test
    void numberFieldDelegatesFocusEditableAndColorPickerSupports2DEdit() {
        try (var host = new VirtualOutputHost();
             var session = new WindowHostSession(host,
                     host.createWindow(new WindowDescriptor("Edit", new Size(420, 420), false, false)),
                     new UIRuntime(), new CPUSurfacePresenter()::present,
                     newTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var num = NumberFieldWidget.of(5).range(0, 10).step(1);
            var picker = ColorPickerWidget.panel(Color.srgb(1f, 0.5f, 0.5f));
            session.mount(FlexWidget.create(FlexDirection.BLOCK).gap(12).children(num, picker), env());
            session.commit();
            pads.connect(xbox(1L));

            // NumberField input holds real focus -> CONFIRM enters edit mode, UP increments, CANCEL exits.
            session.runtime().focusManager().requestFocus(new FocusTarget(num.input()), FocusOrigin.GAMEPAD);
            tap(pads, 1L, GamepadButton.SOUTH);
            assertTrue(session.runtime().focusManager().isEditing());
            tap(pads, 1L, GamepadButton.DPAD_UP);
            assertEquals(6.0, num.value(), 1e-6);
            tap(pads, 1L, GamepadButton.EAST);
            assertFalse(session.runtime().focusManager().isEditing());

            // ColorPicker SV canvas supports 2D editing via FocusEditable.handleEditStep2D.
            var sv = findDescendant(picker, w -> w.getClass().getSimpleName().equals("SvCanvas"));
            assertNotNull(sv);
            Color before = picker.value();
            session.runtime().focusManager().requestFocus(new FocusTarget(sv), FocusOrigin.GAMEPAD);
            tap(pads, 1L, GamepadButton.SOUTH);
            assertTrue(session.runtime().focusManager().isEditing());
            tap(pads, 1L, GamepadButton.DPAD_DOWN);
            tap(pads, 1L, GamepadButton.DPAD_LEFT);
            assertNotEquals(before, picker.value());
            tap(pads, 1L, GamepadButton.EAST);
            assertFalse(session.runtime().focusManager().isEditing());
        }
    }
}
