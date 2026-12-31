package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.Arena;
import java.time.LocalDate;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.scene.tree.SceneDamage;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ButtonMatrixRow;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.glavo.oruto.widgets.CalendarWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 118 sub-control partial recording via {@code PartDisplayListCache}
/// and narrow {@link CPURenderer} physical damage regions across pilot controls.
@NotNullByDefault
final class SubControlPartialDamageTest {
    private static Environment env() {
        return Environment.empty()
                .with(Theme.KEY, Themes.light())
                .with(TextWidget.FONTS, TestFonts.chain());
    }

    private static float totalArea(DamageRegion region) {
        float sum = 0f;
        for (Rect r : region.rects()) sum += r.width() * r.height();
        return sum;
    }

    private static long totalPhysicalArea(IntDamageRegion region) {
        long sum = 0L;
        for (IntRect r : region.rects()) sum += (long) r.width() * r.height();
        return sum;
    }

    private static IntDamageRegion renderDiff(Scene prev, Scene next) {
        int w = Math.max(1, (int) Math.ceil(next.viewportSize().width()));
        int h = Math.max(1, (int) Math.ceil(next.viewportSize().height()));
        var renderer = new CPURenderer(1);
        try (var arena = Arena.ofConfined()) {
            var buf = arena.allocate((long) w * h * 4L, 16);
            var target = CPURenderTarget.of(buf, w, h, w * 4,
                    ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.PREMULTIPLIED, ColorSpace.SRGB);
            renderer.render(prev, target, SceneRenderResources.EMPTY);
            var logicalDamage = SceneDamage.computeDamageRegion(prev, next);
            renderer.render(next, target, SceneRenderResources.EMPTY, logicalDamage);
            return java.util.Objects.requireNonNull(renderer.lastRenderedPhysicalDamageRegion(),
                    "Expected partial physical damage region");
        }
    }

    /// Moving keyboard focus in CalendarWidget from day 10 to day 11 re-records strictly 2 day cells
    /// and damages less than 15% of the calendar area.
    @Test
    void calendarFocusMoveReRecordsTwoCellsAndDamagesNarrowRegion() {
        try (var h = HeadlessTestPlatform.create(new Size(320f, 340f), 1f, Color.WHITE)) {
            var calendar = CalendarWidget.of(LocalDate.of(2025, 5, 10));
            h.mount(calendar, env());
            h.commit();

            var prev = java.util.Objects.requireNonNull(h.runtime().lastScene());
            var calBounds = java.util.Objects.requireNonNull(
                    java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot()).entry(calendar, null)).worldBounds();
            calendar.resetDayCellRecordCount();

            // Focus the actual DayGrid (SemanticRole.GRID) and press Right arrow (day 10 -> day 11).
            var hits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
            var dayGridEntry = hits.entries().stream()
                    .filter(e -> e.partId() == null && e.widget().semanticRole() == SemanticRole.GRID)
                    .findFirst().orElseThrow();
            h.runtime().focusManager().requestFocus(new FocusTarget(dayGridEntry.widget()), FocusOrigin.KEYBOARD);
            h.commit();
            prev = java.util.Objects.requireNonNull(h.runtime().lastScene());
            calendar.resetDayCellRecordCount();

            h.runtime().inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, PhysicalKey.RIGHT, null, null, false, null, 0, 10L));
            h.runtime().inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, PhysicalKey.RIGHT, null, null, false, null, 0, 11L));
            h.commit();

            var next = java.util.Objects.requireNonNull(h.runtime().lastScene());
            assertEquals(2, calendar.dayCellRecordCount(),
                    "Moving focus from day 10 to 11 must re-record strictly 2 cells");

            var phys = renderDiff(prev, next);
            float ratio = totalPhysicalArea(phys) / Math.max(1f, calBounds.width() * calBounds.height());
            assertTrue(ratio < 0.15f,
                    "Expected CalendarWidget focus move damage < 15%, got " + (ratio * 100f) + "%");
        }
    }

    /// Toggling caret visibility in a wide 400dp TextInput damages less than 10% of the field area.
    @Test
    void textInputCaretBlinkDamagesOnlyCaretNeighborhood() {
        try (var h = HeadlessTestPlatform.create(new Size(420f, 80f), 1f, Color.WHITE)) {
            var input = TextInput.of("Hello, partial damage caret blink world!");
            h.mount(BoxWidget.create().width(400f).child(input), env());
            h.runtime().focusManager().requestFocus(new FocusTarget(input), FocusOrigin.KEYBOARD);
            input.setCaretVisible(true);
            h.commit();
            var prev = java.util.Objects.requireNonNull(h.runtime().lastScene());
            var inputBounds = java.util.Objects.requireNonNull(
                    java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot()).entry(input, null)).worldBounds();

            input.setCaretVisible(false);
            h.commit();
            var next = java.util.Objects.requireNonNull(h.runtime().lastScene());

            var phys = renderDiff(prev, next);
            float ratio = totalPhysicalArea(phys) / Math.max(1f, inputBounds.width() * inputBounds.height());
            assertTrue(ratio < 0.10f,
                    "Expected TextInput caret blink damage < 10%, got " + (ratio * 100f) + "%");
        }
    }

    /// Nudging SliderWidget by 1 step damages strictly the indicator delta and old/new thumb region.
    @Test
    void sliderSingleStepDamagesOnlyDeltaAndThumb() {
        try (var h = HeadlessTestPlatform.create(new Size(400f, 64f), 1f, Color.WHITE)) {
            var slider = SliderWidget.of(0, 100, 1, 20);
            h.mount(BoxWidget.create().width(400f).child(slider), env());
            h.runtime().focusManager().requestFocus(new FocusTarget(slider), FocusOrigin.KEYBOARD);
            assertTrue(h.runtime().inputDispatcher().dispatch(
                    new UINavigationEvent(UINavigationAction.CONFIRM, false, 1, 1)));
            h.commit();
            var prev = java.util.Objects.requireNonNull(h.runtime().lastScene());
            var sliderBounds = java.util.Objects.requireNonNull(
                    java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot()).entry(slider, null)).worldBounds();

            assertTrue(h.runtime().inputDispatcher().dispatch(
                    new UINavigationEvent(UINavigationAction.STEP_NEXT, false, 1, 2)));
            h.commit();
            var next = java.util.Objects.requireNonNull(h.runtime().lastScene());
            assertEquals(21, slider.value());

            var logical = SceneDamage.computeDamageRegion(prev, next);
            float ratio = totalArea(logical) / Math.max(1f, sliderBounds.width() * sliderBounds.height());
            assertTrue(ratio < 0.35f,
                    "Expected SliderWidget 1-step damage < 35%, got " + (ratio * 100f) + "%");
            assertFalse(logical.intersects(new Rect(sliderBounds.maxX() - 40f, sliderBounds.y(), 30f, sliderBounds.height())),
                    "Far right track end must remain untouched on a step at value 20 -> 21");
        }
    }

    /// Moving pointer hover between two cells in ButtonMatrixWidget re-records strictly 2 cells
    /// and restricts damage to those 2 cells.
    @Test
    void buttonMatrixHoverMoveReRecordsTwoCells() {
        try (var h = HeadlessTestPlatform.create(new Size(320f, 240f), 1f, Color.WHITE)) {
            var matrix = ButtonMatrixWidget.of(
                    ButtonMatrixRow.labels("1", "2", "3", "4"),
                    ButtonMatrixRow.labels("5", "6", "7", "8"),
                    ButtonMatrixRow.labels("9", "10", "11", "12"));
            h.mount(matrix, env());
            h.commit();

            var hits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
            var p1 = java.util.Objects.requireNonNull(matrix.partIdOf("1"));
            var p2 = java.util.Objects.requireNonNull(matrix.partIdOf("2"));
            var r1 = hits.entries().stream().filter(e -> e.widget() == matrix && p1.equals(e.partId()))
                    .findFirst().orElseThrow().worldBounds();
            var r2 = hits.entries().stream().filter(e -> e.widget() == matrix && p2.equals(e.partId()))
                    .findFirst().orElseThrow().worldBounds();

            h.runtime().inputDispatcher().dispatch(new PointerEvent(
                    1, PointerKind.MOUSE, PointerAction.MOVE, r1.centerX(), r1.centerY(),
                    10L, hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            var prev = java.util.Objects.requireNonNull(h.runtime().lastScene());
            matrix.resetPartRecordCount();

            hits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
            h.runtime().inputDispatcher().dispatch(new PointerEvent(
                    1, PointerKind.MOUSE, PointerAction.MOVE, r2.centerX(), r2.centerY(),
                    20L, hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            var next = java.util.Objects.requireNonNull(h.runtime().lastScene());

            assertEquals(2, matrix.partRecordCount(),
                    "Moving hover from cell 1 to cell 2 must re-record strictly 2 cells");

            var logical = SceneDamage.computeDamageRegion(prev, next);
            assertTrue(logical.intersects(r1));
            assertTrue(logical.intersects(r2));
            var matrixBounds = java.util.Objects.requireNonNull(hits.entry(matrix, null)).worldBounds();
            float ratio = totalArea(logical) / Math.max(1f, matrixBounds.width() * matrixBounds.height());
            assertTrue(ratio < 0.25f,
                    "Expected ButtonMatrix hover move damage < 25%, got " + (ratio * 100f) + "%");
        }
    }
}
