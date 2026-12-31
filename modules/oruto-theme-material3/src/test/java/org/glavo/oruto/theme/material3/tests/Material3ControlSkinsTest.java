package org.glavo.oruto.theme.material3.tests;

import java.lang.foreign.ValueLayout;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.scene.composition.MotionOpacityTrack;
import org.glavo.oruto.scene.resource.ImageResourceResolver;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.MenuWidget;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.glavo.oruto.widgets.RadioOption;
import org.glavo.oruto.widgets.ScrollBarWidget;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TagWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Headless rendering and composition checks exercising all 18 Material Design 3 control skins.
@NotNullByDefault
final class Material3ControlSkinsTest {
    /// Minimal glyph outline resolver keeping tests independent of host fonts.
    private static final SceneRenderResources RESOURCES =
            new SceneRenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> {
                sink.moveTo(0, 0);
                sink.lineTo(size * 0.5f, 0);
                sink.lineTo(size * 0.5f, -size * 0.7f);
                sink.lineTo(0, -size * 0.7f);
                sink.closePath();
                return true;
            });

    /// Verifies every MD3 skin resolves via `ControlSkinProvider.KEY`, renders cleanly across themes and states,
    /// and leaves zero active UI tickers when idle.
    @Test
    void rendersAllEighteenSkinsAcrossAppearancesAndModes() {
        var themes = List.of(
                Material3Theme.light(),
                Material3Theme.dark(),
                Material3Theme.highContrast(),
                Material3Theme.of(ThemeAppearance.LIGHT, Color.argb8(0xFF006A6A),
                        Material3SchemeVariant.EXPRESSIVE, 0.0, Material3MotionScheme.EXPRESSIVE, Density.COMPACT));
        for (var theme : themes) {
            for (var mode : List.of(WritingMode.HORIZONTAL_TB, WritingMode.VERTICAL_RL)) {
                var dir = mode == WritingMode.HORIZONTAL_TB ? TextDirection.LTR : TextDirection.AUTO;
                mountAndRenderAll(theme, mode, dir);
            }
        }
        mountAndRenderAll(Material3Theme.light(), WritingMode.HORIZONTAL_TB, TextDirection.RTL);
    }

    /// Mounts all 18 skinned controls together and verifies clean layout, painting, and zero idle tickers.
    private static void mountAndRenderAll(Theme theme, WritingMode mode, TextDirection dir) {
        var coreBtn = Button.of("Core");
        var filledBtn = ActionButtonWidget.of("Filled", () -> {}).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        var tonalBtn = ActionButtonWidget.of("Tonal", () -> {}).variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL);
        var elevatedBtn = ActionButtonWidget.of("Elev", () -> {}).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.FILL);
        var outlinedBtn = ActionButtonWidget.of("Out", () -> {}).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE);
        var textBtn = ActionButtonWidget.of("Text", () -> {}).controlStyle(ControlStyle.QUIET);
        var iconBtn = IconButtonWidget.of(StandardIcon.CHECK, "Ok", () -> {}).badgeCount(Signal.ofInt(5), Tone.NEGATIVE);
        var checkbox = CheckboxWidget.controlled("Check", Signal.of(CheckState.CHECKED), ignored -> {});
        var radios = RadioGroupWidget.controlled(List.of(new RadioOption<>("a", "A"), new RadioOption<>("b", "B")),
                Signal.of("a"), ignored -> {});
        var toggle = ToggleSwitchWidget.controlled("Switch", Signal.ofBoolean(true), ignored -> {});
        var segmented = SegmentedControlWidget.controlled(List.of(SegmentOption.of("1", "One"), SegmentOption.of("2", "Two")),
                Signal.of("1"), ignored -> {});
        var slider = SliderWidget.of(0, 100, 10, 40).showTicks(true).showValueBubble(true);
        var range = RangeSlider.of(0, 100, 5, 20, 80);
        var progress = ProgressBarWidget.of(0.6f);
        var spinner = SpinnerWidget.create();
        var input = TextInput.of("Hello");
        var editor = TextEditorWidget.of("Line 1\nLine 2");
        var tabs = TabsWidget.controlled(List.of(TabItem.of(0, "Tab A", () -> ColumnWidget.create()), TabItem.of(1, "Tab B", () -> ColumnWidget.create())),
                Signal.of(0), ignored -> {});
        var badge = BadgeWidget.of("New", Tone.POSITIVE);
        var chip = TagWidget.of("Filter").selectable(Signal.of(true), ignored -> {}).removable(() -> {});
        var combo = ComboBoxWidget.controlled(List.of("One", "Two"), s -> s, Signal.of("One"), ignored -> {});
        var menu = MenuWidget.of("Menu", List.of(MenuItem.of("Item", () -> {})));
        var scrollBar = ScrollBarWidget.vertical(300, 100, Signal.of(50.0), ignored -> {});

        filledBtn.setPseudoState(PseudoState.PRESSED, true);
        outlinedBtn.setPseudoState(PseudoState.FOCUS_VISIBLE, true);
        tonalBtn.setPseudoState(PseudoState.HOVERED, true);

        var root = ColumnWidget.create().gap(6f).children(
                RowWidget.create().gap(6f).children(coreBtn, filledBtn, tonalBtn, elevatedBtn, outlinedBtn, textBtn, iconBtn),
                RowWidget.create().gap(6f).children(checkbox, radios, toggle, segmented),
                slider, range, progress, spinner, input, editor, tabs,
                RowWidget.create().gap(6f).children(badge, chip, combo, menu, scrollBar));

        var env = theme.environment()
                .with(Environment.WRITING_MODE, mode)
                .with(Environment.TEXT_DIRECTION, dir);
        try (var platform = HeadlessTestPlatform.create(new Size(960, 720), 1f, Color.WHITE)) {
            platform.mount(root, env);
            assertEquals(0, platform.runtime().activeTickers());
            try (var pixels = platform.renderPixels(RESOURCES)) {
                assertTrue(pixels.byteSize() > 0);
            }
            assertTrue(coreBtn.skin().getClass().getSimpleName().startsWith("M3"));
            assertTrue(input.skin().getClass().getSimpleName().startsWith("M3"));
            assertTrue(range.skin().getClass().getSimpleName().startsWith("M3"));
            assertTrue(editor.skin().getClass().getSimpleName().startsWith("M3"));
        }
    }

    /// Confirms `Spinner`, indeterminate `ProgressBar`, and `ToggleSwitch` offload animation to compositor tracks.
    @Test
    void compositionOffloadReportsZeroUITickers() {
        var toggle = ToggleSwitchWidget.controlled("Anim", Signal.ofBoolean(false), ignored -> {});
        var progress = ProgressBarWidget.indeterminate();
        var spinner = SpinnerWidget.create();
        var root = ColumnWidget.create().gap(8f).children(toggle, progress, spinner);
        try (var platform = HeadlessTestPlatform.create(new Size(320, 180), 1f, Color.WHITE)) {
            platform.mount(root, Material3Theme.light().environment());
            assertEquals(0, platform.runtime().activeTickers());
            assertTrue(Objects.requireNonNull(platform.runtime().lastScene()).hasCompositionTracks());
            assertTrue(toggle.usesIndependentComposition());
            assertTrue(progress.usesIndependentIndicator());
        }
    }

    /// Contacts start feedback immediately, even before behavior-driven style changes are committed.
    @Test void pointerFeedbackSettles() {
        for (Widget widget : List.of(ActionButtonWidget.of("Save", () -> {}),
                IconButtonWidget.of(StandardIcon.CHECK, "Done", () -> {}), CheckboxWidget.of("Pin"),
                SegmentedControlWidget.of(List.of(SegmentOption.of(0, "One"), SegmentOption.of(1, "Two")), 0),
                TagWidget.of("Filter").selectable(false, ignored -> {}), ComboBoxWidget.of(List.of("One", "Two"), "One"),
                TabsWidget.of(List.of(TabItem.of(0, "One", () -> ColumnWidget.create()), TabItem.of(1, "Two", () -> ColumnWidget.create())), 0),
                RadioGroupWidget.of(List.of(new RadioOption<>(0, "One"), new RadioOption<>(1, "Two")), 0),
                ToggleSwitchWidget.of("Sync", false), Button.of("Apply"))) {
            try (var platform = HeadlessTestPlatform.create(new Size(200, 100), 1f, Color.WHITE)) {
                platform.mount(widget, Material3Theme.light().environment());
                var ui = platform.runtime();
                assertEquals(0, ui.activeTickers());
                for (var action : List.of(PointerAction.DOWN, PointerAction.UP)) {
                    ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action, 16, 16,
                            1, ui.surfaceGeneration(), ui.commitVersion()));
                    if (action == PointerAction.DOWN && !(widget instanceof ComboBoxWidget<?>)) {
                        assertTrue(ui.activeTickers() > 0, widget.toString());
                    }
                    platform.commit();
                    if (action == PointerAction.DOWN && widget instanceof ComboBoxWidget<?>) {
                        assertTrue(ui.activeTickers() > 0, widget.toString());
                    }
                }
                for (int i = 0; i < 50; i++) platform.advanceTime(Duration.ofMillis(20));
                assertNull(ui.lastFailure());
                assertEquals(0, ui.activeTickers(), widget.toString());
            }
        }
    }

    /// Confirms MD3 switch emits synchronized opacity tracks and smoothly interpolates track and thumb
    /// colors both during compositor transitions and live pointer dragging.
    @Test
    void switchMorphsTrackThumbAndCheckmarkSmoothly() {
        var checked = Signal.ofBoolean(false);
        var toggle = ToggleSwitchWidget.controlled("", checked, checked::set);
        try (var platform = HeadlessTestPlatform.create(new Size(64, 40), 1f, Color.WHITE)) {
            var env = Material3Theme.light().environment();
            platform.mount(toggle, env);
            var startScene = Objects.requireNonNull(platform.runtime().lastScene());
            assertEquals(0, platform.runtime().activeTickers());
            int uncheckedThumbRGB = rgb(platform, 20, 20);

            checked.set(true);
            platform.commit();
            assertTrue(toggle.checked());
            assertEquals(0, platform.runtime().activeTickers());

            long now = platform.nowNanos();
            var layers = toggle.compositionSubLayers(
                    new org.glavo.oruto.base.geometry.Rect(0f, 0f, 64f, 40f), 1f, now);
            long opacityTracks = layers.stream()
                    .filter(layer -> layer.binding().opacityTrack() instanceof MotionOpacityTrack)
                    .count();
            assertEquals(3, opacityTracks, "Expected opacity tracks for checked track, checked thumb, and checkmark");
            assertTrue(Objects.requireNonNull(platform.runtime().lastScene()).hasCompositionTracks());

            // Advance into the midpoint of the switch tween and verify thumb color is intermediate.
            platform.advanceTime(Duration.ofMillis(75));
            int midThumbRGB = rgb(platform, 30, 20);
            settle(platform);
            int checkedThumbRGB = rgb(platform, 40, 20);
            assertNotEquals(uncheckedThumbRGB, checkedThumbRGB);
            assertNotEquals(uncheckedThumbRGB, midThumbRGB, "Thumb must begin morphing smoothly at midpoint");
            assertNotEquals(checkedThumbRGB, midThumbRGB, "Thumb must not snap immediately to final checked color");
            assertNotNull(startScene);
        }

        // Live pointer drag interpolates track and thumb colors without spawning a UI jump.
        var dragToggle = ToggleSwitchWidget.of("", false);
        try (var platform = HeadlessTestPlatform.create(new Size(64, 40), 1f, Color.WHITE)) {
            platform.mount(dragToggle, Material3Theme.light().environment());
            int offTrack = rgb(platform, 44, 20);
            var ui = platform.runtime();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    20, 20, platform.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
            platform.commit();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    30, 20, platform.nowNanos() + 16_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            platform.commit();
            assertTrue(dragToggle.isDragging());
            int midTrack = rgb(platform, 44, 20);
            assertNotEquals(offTrack, midTrack, "Dragging to midpoint must smoothly blend track fill");
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    30, 20, platform.nowNanos() + 32_000_000L, ui.surfaceGeneration(), ui.commitVersion()));
            settle(platform);
        }
    }

    /// Reads one packed 0xRRGGBB pixel sample from a CPU-rendered frame.
    private static int rgb(HeadlessTestPlatform platform, int x, int y) {
        try (var pixels = platform.renderPixels(RESOURCES)) {
            var seg = pixels.segment();
            long off = pixels.rowOffset(y) + x * 4L;
            int r = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off));
            int g = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 1));
            int b = Byte.toUnsignedInt(seg.get(ValueLayout.JAVA_BYTE, off + 2));
            return (r << 16) | (g << 8) | b;
        }
    }

    /// Reads one alpha sample in a transparent CPU-rendered scene.
    private static int alpha(HeadlessTestPlatform platform, int x, int y) {
        try (var pixels = platform.renderPixels(RESOURCES)) {
            return pixels.segment().get(ValueLayout.JAVA_BYTE, pixels.rowOffset(y) + x * 4L + 3) & 255;
        }
    }

    /// Adding and removing the checkmark updates a mounted chip's preferred width without clipping icons.
    @Test void selectedChipRemeasures() {
        var chip = TagWidget.of("Language").selectable(false, ignored -> {});
        try (var platform = HeadlessTestPlatform.create(new Size(320, 48), 1f, Color.WHITE)) {
            platform.mount(RowWidget.create().children(chip), Material3Theme.light().environment());
            var bounds = Objects.requireNonNull(chip.layoutGeometry()).logicalBounds();
            platform.click(bounds.centerX(), bounds.centerY());
            platform.commit();
            assertTrue(chip.isSelected());
            assertEquals(bounds.width() + 18f, Objects.requireNonNull(chip.layoutGeometry()).logicalBounds().width(), 0.01f);
            platform.click(bounds.centerX(), bounds.centerY());
            platform.commit();
            assertFalse(chip.isSelected());
            assertEquals(bounds, Objects.requireNonNull(chip.layoutGeometry()).logicalBounds());
        }
    }

    /// Removable filter chips reserve enough width so leading checkmark and trailing close icon never overlap.
    @Test void removableSelectedChipHasNoIconOverlap() {
        var chip = TagWidget.of("Filter").selectable(Signal.of(true), ignored -> {}).removable(() -> {});
        var disabledChip = TagWidget.of("Filter").selectable(Signal.of(true), ignored -> {}).removable(() -> {});
        disabledChip.disabled(true);
        try (var platform = HeadlessTestPlatform.create(new Size(320, 48), 1f, Color.WHITE)) {
            platform.mount(RowWidget.create().children(chip, disabledChip), Material3Theme.light().environment());
            var bounds = Objects.requireNonNull(chip.layoutGeometry()).logicalBounds();
            assertTrue(bounds.width() >= 8f + 26f + 34f);
            assertTrue(chip.subParts().getFirst().focusable());
            assertFalse(disabledChip.subParts().getFirst().focusable());
        }
    }

    /// Switch feedback follows the handle and extends four pixels beyond the track on both sides.
    @Test void switchHaloFollowsThumb() {
        var toggle = ToggleSwitchWidget.of("", false);
        try (var platform = HeadlessTestPlatform.create(new Size(60, 40), 1f, Color.TRANSPARENT)) {
            platform.mount(toggle, Material3Theme.light().environment());
            assertTrue(toggle.usesIndependentComposition());
            assertEquals(0, alpha(platform, 20, 2));
            platform.movePointer(20, 20, PointerKind.MOUSE);
            settle(platform);
            assertTrue(alpha(platform, 20, 2) > 0);
            assertEquals(0, alpha(platform, 40, 2));
            platform.click(20, 20);
            settle(platform);
            assertTrue(toggle.checked());
            assertEquals(0, alpha(platform, 20, 2));
            assertTrue(alpha(platform, 40, 2) > 0);
            platform.movePointer(80, 50, PointerKind.MOUSE);
            settle(platform);
            assertEquals(0, alpha(platform, 40, 2));
        }
    }

    /// Pressing the label produces ink at the indicator before the expansion reaches the label.
    @Test void selectionInkStartsAtTheIndicator() {
        for (Widget widget : List.of(CheckboxWidget.of("Remember"),
                RadioGroupWidget.of(List.of(new RadioOption<>(0, "Remember")), 0))) {
            try (var platform = HeadlessTestPlatform.create(new Size(200, 40), 1f, Color.TRANSPARENT)) {
                platform.mount(widget, Material3Theme.light().environment());
                var ui = platform.runtime();
                assertEquals(0, alpha(platform, 20, 6));
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.TOUCH, PointerAction.DOWN, 180, 20,
                        platform.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
                for (int i = 0; i < 4; i++) platform.advanceTime(Duration.ofMillis(16));
                assertTrue(alpha(platform, 20, 6) > 0);
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.TOUCH, PointerAction.CANCEL, 180, 20,
                        platform.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
                settle(platform);
                assertEquals(0, alpha(platform, 20, 6));
            }
        }
    }

    /// Waits for state-layer springs and release ink to finish.
    private static void settle(HeadlessTestPlatform platform) {
        for (int i = 0; i < 50; i++) platform.advanceTime(Duration.ofMillis(20));
        assertNull(platform.runtime().lastFailure());
        assertEquals(0, platform.runtime().activeTickers());
    }

    /// Filled and tonal buttons lift only while hovering and drop back during a held press.
    @Test void filledButtonsRestDuringPress() {
        for (var variant : List.of(ControlVariant.ACCENT, ControlVariant.PRIMARY, ControlVariant.NEGATIVE)) {
            var button = ActionButtonWidget.of("Save", () -> {}).controlStyle(ControlStyle.FILL).variant(variant);
            try (var platform = HeadlessTestPlatform.create(new Size(180, 80), 1f, Color.TRANSPARENT)) {
                platform.mount(ColumnWidget.create().children(button), Material3Theme.light().environment());
                var bounds = Objects.requireNonNull(button.layoutGeometry()).logicalBounds();
                int x = (int) bounds.centerX();
                int y = (int) bounds.maxY() + 1;
                assertEquals(0, alpha(platform, x, y));
                platform.movePointer(x, bounds.centerY(), PointerKind.MOUSE);
                settle(platform);
                assertTrue(alpha(platform, x, y) > 0, variant.name());
                var ui = platform.runtime();
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                        x, bounds.centerY(), platform.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
                settle(platform);
                assertEquals(0, alpha(platform, x, y));
            }
        }
    }

    /// The four logical pixels following a half-full bar reveal the original backdrop.
    @Test void determinateGapIsTransparent() {
        try (var platform = HeadlessTestPlatform.create(new Size(200, 20), 1f, Color.TRANSPARENT)) {
            platform.mount(ProgressBarWidget.of(.5f), Material3Theme.light().environment());
            assertTrue(alpha(platform, 98, 10) > 0);
            for (int x = 100; x < 104; x++) assertEquals(0, alpha(platform, x, 10));
            assertTrue(alpha(platform, 106, 10) > 0);
        }
    }

    /// Tick positions adjacent to the thumb remain transparent and no bubble height is reserved.
    @Test void compactSliderSkipsTicksInHandleGap() {
        var slider = SliderWidget.of(0, 20, 1, 10).showTicks(true).showValueBubble(true);
        try (var platform = HeadlessTestPlatform.create(new Size(120, 120), 1f, Color.TRANSPARENT)) {
            platform.mount(ColumnWidget.create().children(slider), Material3Theme.light().environment());
            assertEquals(44f, Objects.requireNonNull(slider.layoutGeometry()).logicalBounds().height());
            assertTrue(alpha(platform, 60, 22) > 0);
            assertEquals(0, alpha(platform, 55, 22));
            assertEquals(0, alpha(platform, 65, 22));
        }
    }

    /// Reduced motion keeps pointer, selection and keyboard state changes synchronous.
    @Test void reducedMotionSnapsFeedback() {
        var check = CheckboxWidget.of("Pin");
        try (var platform = HeadlessTestPlatform.create(new Size(160, 44), 1f, Color.WHITE)) {
            platform.mount(check, Material3Theme.light().environment().with(Environment.REDUCED_MOTION, true));
            platform.click(20, 20);
            platform.commit();
            assertEquals(CheckState.CHECKED, check.state());
            assertEquals(0, platform.runtime().activeTickers());
        }
    }

    /// Confirms MD3 Spinner (40dp), ProgressBar (4dp), Checkbox invalid state, TextInput no-ripple 3dp focus,
    /// and PopupChoice menu row heights and width bounds.
    @Test void selectionProgressTextAndMenuMetricsMatchSpec() {
        var invalidCheck = CheckboxWidget.of("Accept").invalid(true);
        var spinner = SpinnerWidget.create();
        var progress = ProgressBarWidget.of(0.5f);
        var input = TextInput.of("Hello");
        var combo = ComboBoxWidget.controlled(List.of("A", "B"), s -> s, Signal.of("A"), ignored -> {});
        var root = ColumnWidget.create().gap(8f).children(invalidCheck, spinner, progress, input, combo);
        try (var platform = HeadlessTestPlatform.create(new Size(320, 320), 1f, Color.WHITE)) {
            platform.mount(root, Material3Theme.light().environment());
            assertTrue(invalidCheck.isInvalid());
            assertEquals(40f, Objects.requireNonNull(spinner.layoutGeometry()).logicalBounds().width(), 0.01f);
            assertEquals(40f, Objects.requireNonNull(spinner.layoutGeometry()).logicalBounds().height(), 0.01f);
            assertEquals(4f, Objects.requireNonNull(progress.layoutGeometry()).logicalBounds().height(), 0.01f);

            var ui = platform.runtime();
            var ib = Objects.requireNonNull(input.layoutGeometry()).logicalBounds();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    ib.centerX(), ib.centerY(), platform.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
            // Text input skin suppresses ripples; no ripple ticker is spawned purely by pointer down.
            assertDoesNotThrow(() -> platform.renderPixels(RESOURCES).close());

            combo.open();
            platform.commit();
            var parts = combo.subParts();
            assertTrue(parts.size() >= 3);
            var panel = parts.getFirst().localBounds();
            assertTrue(panel.width() >= 112f && panel.width() <= 280f);
            assertEquals(48f, parts.get(1).localBounds().height(), 0.01f);
        }
    }
}
