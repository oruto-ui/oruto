package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.AnimatedSize;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.MotionScope;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.NumericText;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies unified widget-level, subtree-level, and OS accessibility animation controls.
@NotNullByDefault
class AnimationControlsTest {
    /// Returns a standard light-theme test environment with animations enabled.
    private static Environment testEnv() {
        return Themes.light().environment()
                .with(Environment.ANIMATIONS_ENABLED, true)
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    /// Disabling animations on one control snaps it immediately without affecting sibling controls.
    @Test
    void widgetAnimationsDisabledDoesNotAffectSiblings() {
        var stateA = Signal.ofBoolean(false);
        var stateB = Signal.ofBoolean(false);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 200), 1f, Color.WHITE);
            var swA = (ToggleSwitchWidget) ToggleSwitch.controlled("A", stateA, stateA::set)
                    .animationsEnabled(false).materialize();
            var swB = (ToggleSwitchWidget) ToggleSwitch.controlled("B", stateB, stateB::set)
                    .materialize();
            ui.mount(Flex.block(() -> swA, () -> swB), testEnv());
            ui.commitFrame(1_000_000L);
            assertEquals(0f, swA.thumbPosition(), 0.001f);
            assertEquals(0f, swB.thumbPosition(), 0.001f);

            stateA.set(true);
            stateB.set(true);
            ui.commitFrame(17_000_000L);

            assertEquals(1f, swA.thumbPosition(), 0.001f, "Disabled switch must snap instantaneously");
            assertTrue(swB.thumbPosition() < 1f, "Sibling switch must still animate: " + swB.thumbPosition());
        }
    }

    /// Subtree and composite widget overrides propagate to internal children and spinners.
    @Test
    void compositeWidgetAnimationsEnabledPropagatesToInternalChildren() {
        var toggleState = Signal.ofBoolean(false);
        var selectedTab = Signal.of("one");
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(480, 300), 1f, Color.WHITE);
            var innerToggle = (ToggleSwitchWidget) ToggleSwitch.controlled("Inner", toggleState, toggleState::set)
                    .materialize();
            var innerSpinner = Spinner.create().materialize();
            var tabs = Tabs.controlled(List.of(
                    TabItem.of("one", "One", () -> Text.of("First")),
                    TabItem.of("two", "Two", () -> Text.of("Second"))),
                    selectedTab, selectedTab::set)
                    .animationsEnabled(false);

            var panel = Box.of(Flex.block(() -> innerToggle, () -> innerSpinner, tabs)).animationsEnabled(false);
            ui.mount(panel, testEnv());
            ui.commitFrame(1_000_000L);
            assertEquals(0, ui.activeTickers(), "Disabled container must suppress spinner ticker");

            toggleState.set(true);
            selectedTab.set("two");
            ui.commitFrame(17_000_000L);
            assertEquals(1f, innerToggle.thumbPosition(), 0.001f);
            assertEquals(0, ui.activeTickers(), "Disabled Tabs and Spinner must produce zero active tickers");
        }
    }

    /// Nested re-enable works inside disabled subtrees, yet OS REDUCED_MOTION and E_PAPER always win.
    @Test
    void nestedReEnableRespectsOsReducedMotionAndEPaper() {
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 300), 1f, Color.WHITE);
            var a = Text.of("A").materialize();
            var b = Text.of("B").materialize();
            var c = Text.of("C").animationsEnabled(true).materialize();
            var d = Text.of("D").materialize();

            var nestedInWidget = Box.of(MotionScope.enabled(true, () -> d)).animationsEnabled(false);
            var root = MotionScope.disabled(Flex.block(() -> a, MotionScope.enabled(true, () -> b), () -> c, nestedInWidget));
            ui.mount(root, testEnv());
            ui.commitFrame(1_000_000L);

            assertFalse(a.animationsEnabled());
            assertTrue(b.animationsEnabled());
            assertTrue(c.animationsEnabled());
            assertTrue(d.animationsEnabled(),
                    "MotionScope.enabled(true) must override enclosing widget.animationsEnabled(false) even when root explicitly sets true");

            // OS REDUCED_MOTION overrides all nested re-enables.
            ui.updateEnvironment(testEnv().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(2_000_000L);
            assertFalse(a.animationsEnabled());
            assertFalse(b.animationsEnabled());
            assertFalse(c.animationsEnabled());
            assertFalse(d.animationsEnabled());

            // E-paper display medium overrides all nested re-enables even when REDUCED_MOTION is false.
            ui.updateEnvironment(testEnv()
                    .with(Environment.REDUCED_MOTION, false)
                    .with(Environment.DISPLAY_MEDIUM, DisplayMedium.E_PAPER));
            ui.commitFrame(3_000_000L);
            assertFalse(a.animationsEnabled());
            assertFalse(b.animationsEnabled());
            assertFalse(c.animationsEnabled());
            assertFalse(d.animationsEnabled());
        }
    }

    /// Flipping MotionScope's signal false mid-flight snaps active tickers to zero without remounting.
    @Test
    void reactiveMotionScopeSnapsMidFlightAndPreservesMount() {
        var animEnabled = Signal.ofBoolean(true);
        var number = Signal.ofInt(10);
        var wide = Signal.ofBoolean(false);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(480, 300), 1f, Color.WHITE);
            var spinner = Spinner.create().materialize();
            var numeric = NumericText.of(number).materialize();
            var sizing = AnimatedSize.of(Switch.of(Signal.computed(wide::get),
                    isWide -> Box.create().size(isWide ? 220f : 80f, 40f)))
                    .spring(SpringSpec.SMOOTH)
                    .materialize();

            ui.mount(MotionScope.enabled(animEnabled, Flex.block(() -> spinner, () -> numeric, () -> sizing)), testEnv());
            ui.commitFrame(1_000_000L);

            MountId spinnerMount = spinner.mountId();
            MountId numericMount = numeric.mountId();
            MountId sizingMount = sizing.mountId();

            number.set(999);
            wide.set(true);
            ui.commitFrame(17_000_000L);
            assertTrue(ui.activeTickers() > 0, "Expected running animations while MotionScope is enabled");

            animEnabled.set(false);
            ui.commitFrame(33_000_000L);

            assertEquals(spinnerMount, spinner.mountId());
            assertEquals(numericMount, numeric.mountId());
            assertEquals(sizingMount, sizing.mountId());
            assertEquals(0, ui.activeTickers(), "Disabling MotionScope mid-flight must stop all tickers");
        }
    }

    /// TransactionPolicy.DISABLE_ALL converges with widget-owned springs and spinners.
    @Test
    void disableAllStopsWidgetSpringsAndSpinners() {
        var toggleState = Signal.ofBoolean(false);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 200), 1f, Color.WHITE);
            var sw = (ToggleSwitchWidget) ToggleSwitch.controlled("Toggle", toggleState, toggleState::set)
                    .materialize();
            var spinner = Spinner.create().materialize();
            var container = Box.of(Flex.block(() -> sw, () -> spinner))
                    .transactionPolicy(TransactionPolicy.DISABLE_ALL);

            ui.mount(container, testEnv());
            ui.commitFrame(1_000_000L);
            assertEquals(0, ui.activeTickers());

            toggleState.set(true);
            ui.commitFrame(17_000_000L);
            assertEquals(1f, sw.thumbPosition(), 0.001f);
            assertEquals(0, ui.activeTickers());
        }
    }

    /// Surface override merging preserves ANIMATIONS_ENABLED from the popup's logical owner.
    @Test
    void popupEnvironmentInheritsAnimationsEnabled() {
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400, 200), 1f, Color.WHITE);
            var owner = Text.of("Anchor").materialize();
            ui.mount(MotionScope.disabled(() -> owner), testEnv());
            ui.commitFrame(1_000_000L);

            var hostEnv = testEnv().with(Environment.RENDER_SCALE, 2.0f);
            var popupEnv = Environment.mergeSurfaceOverrides(owner.environment(), hostEnv);
            assertFalse(popupEnv.get(Environment.ANIMATIONS_ENABLED));
            assertFalse(popupEnv.effectiveAnimationsEnabled());
            assertEquals(2.0f, popupEnv.get(Environment.RENDER_SCALE));
        }
    }
}
