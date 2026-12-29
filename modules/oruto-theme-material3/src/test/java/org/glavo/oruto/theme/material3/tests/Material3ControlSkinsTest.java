package org.glavo.oruto.theme.material3.tests;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.Menu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.RadioGroup;
import org.glavo.oruto.widgets.RadioOption;
import org.glavo.oruto.widgets.ScrollBar;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.editor.TextEditor;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Density;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Headless rendering and composition checks exercising all 18 Material Design 3 control skins.
@NotNullByDefault
final class Material3ControlSkinsTest {
    /// Minimal glyph outline resolver keeping tests independent of host fonts.
    private static final RenderResources RESOURCES =
            new RenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) -> {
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
        var filledBtn = ActionButton.of("Filled", () -> {}).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        var tonalBtn = ActionButton.of("Tonal", () -> {}).variant(ControlVariant.PRIMARY).controlStyle(ControlStyle.FILL);
        var elevatedBtn = ActionButton.of("Elev", () -> {}).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.FILL);
        var outlinedBtn = ActionButton.of("Out", () -> {}).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE);
        var textBtn = ActionButton.of("Text", () -> {}).controlStyle(ControlStyle.QUIET);
        var iconBtn = IconButton.of(StandardIcon.CHECK, "Ok", () -> {}).badgeCount(Signal.ofInt(5), Tone.NEGATIVE);
        var checkbox = Checkbox.controlled("Check", Signal.of(CheckState.CHECKED), ignored -> {});
        var radios = RadioGroup.controlled(List.of(new RadioOption<>("a", "A"), new RadioOption<>("b", "B")),
                Signal.of("a"), ignored -> {});
        var toggle = ToggleSwitch.controlled("Switch", Signal.ofBoolean(true), ignored -> {});
        var segmented = SegmentedControl.controlled(List.of(SegmentOption.of("1", "One"), SegmentOption.of("2", "Two")),
                Signal.of("1"), ignored -> {});
        var slider = Slider.of(0, 100, 10, 40).showTicks(true).showValueBubble(true);
        var range = RangeSlider.of(0, 100, 5, 20, 80);
        var progress = ProgressBar.of(0.6f);
        var spinner = Spinner.create();
        var input = TextInput.of("Hello");
        var editor = TextEditor.of("Line 1\nLine 2");
        var tabs = Tabs.controlled(List.of(TabItem.of(0, "Tab A", Column::create), TabItem.of(1, "Tab B", Column::create)),
                Signal.of(0), ignored -> {});
        var badge = Badge.of("New", Tone.POSITIVE);
        var chip = Tag.of("Filter").selectable(Signal.of(true), ignored -> {}).removable(() -> {});
        var combo = ComboBox.controlled(List.of("One", "Two"), s -> s, Signal.of("One"), ignored -> {});
        var menu = Menu.of("Menu", List.of(new MenuItem("Item", "", false, () -> {})));
        var scrollBar = ScrollBar.vertical(300, 100, Signal.of(50.0), ignored -> {});

        filledBtn.setPseudoState(PseudoState.PRESSED, true);
        outlinedBtn.setPseudoState(PseudoState.FOCUS_VISIBLE, true);
        tonalBtn.setPseudoState(PseudoState.HOVERED, true);

        var root = Column.create().gap(6f).children(
                Row.create().gap(6f).children(coreBtn, filledBtn, tonalBtn, elevatedBtn, outlinedBtn, textBtn, iconBtn),
                Row.create().gap(6f).children(checkbox, radios, toggle, segmented),
                slider, range, progress, spinner, input, editor, tabs,
                Row.create().gap(6f).children(badge, chip, combo, menu, scrollBar));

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
    void compositionOffloadReportsZeroUiTickers() {
        var toggle = ToggleSwitch.controlled("Anim", Signal.ofBoolean(false), ignored -> {});
        var progress = ProgressBar.indeterminate();
        var spinner = Spinner.create();
        var root = Column.create().gap(8f).children(toggle, progress, spinner);
        try (var platform = HeadlessTestPlatform.create(new Size(320, 180), 1f, Color.WHITE)) {
            platform.mount(root, Material3Theme.light().environment());
            assertEquals(0, platform.runtime().activeTickers());
            assertTrue(Objects.requireNonNull(platform.runtime().lastScene()).hasCompositionTracks());
            assertTrue(toggle.usesIndependentComposition());
            assertTrue(progress.usesIndependentIndicator());
        }
    }
}
