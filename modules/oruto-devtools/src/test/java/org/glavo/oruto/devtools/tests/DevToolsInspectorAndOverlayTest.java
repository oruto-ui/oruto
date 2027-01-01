package org.glavo.oruto.devtools.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleOrigin;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.devtools.ui.DevToolsOverlayPainter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.ActionButtonWidget;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises real event routing, diagnostic paint recording and CPU rasterization.
@NotNullByDefault
final class DevToolsInspectorAndOverlayTest {
    /// The inspector receives immutable, live part samples with declaration provenance.
    @Test void inspectPartStyles() {
        var opacity = Signal.ofFloat(.75f);
        var slider = RangeSlider.of(0, 100, 1, 25, 75);
        slider.style(s -> s.part(RangeSlider.UPPER_THUMB, p -> p.opacity(opacity::get)));
        try (var app = HeadlessTestPlatform.create(new Size(180, 32), 1, Color.WHITE)) {
            app.mount(slider);
            var parts = slider.inspectPartStyles();
            assertThrows(UnsupportedOperationException.class, parts::clear);
            var rows = parts.get(RangeSlider.UPPER_THUMB);
            assertThrows(UnsupportedOperationException.class, rows::clear);
            assertEquals(1, rows.size());
            var row = rows.getFirst();
            assertSame(StyleKey.OPACITY, row.key());
            assertEquals(StyleOrigin.APPLICATION, row.origin());
            assertTrue(row.dynamic());
            assertFalse(row.animating());
            assertEquals(.75f, row.targetValue());
            opacity.set(.25f);
            app.commit();
            assertEquals(.75f, row.presentedValue());
            assertEquals(.25f, slider.inspectPartStyles().get(RangeSlider.UPPER_THUMB).getFirst().presentedValue());
        }
    }

    /// Clicking a scrolled tree row after visiting Simulate selects the same application node.
    @Test void inspectorPagesRetainScrollWithoutTickers() {
        var items = new BoxWidget[40];
        for (int i = 0; i < items.length; i++) items[i] = BoxWidget.create().height(6);
        var root = ColumnWidget.create().children(items);
        try (var app = HeadlessTestPlatform.create(new Size(960, 400), 1, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (_, _, _, _, _) -> true, root)) {
            app.mount(tools.rootWidget());
            tools.setOpen(true);
            app.commit();
            var ui = app.runtime();
            // Skip the title, root and first eight children at a pitch of 21 pixels.
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.SCROLL, 900, 94, 0, 0, 210, false, 0, 0, 0,
                    1, ui.surfaceGeneration(), ui.commitVersion()));
            app.commit();
            tools.setActiveTab(3);
            app.commit();
            tools.setActiveTab(0);
            app.commit();
            assertEquals(0, ui.activeTickers());
            app.click(900, 94);
            assertSame(items[8], tools.selected());
            assertNull(ui.lastFailure());
        }
    }

    /// Picking observes controls without activating them or requiring keyboard focus.
    @Test void inspectApplication() {
        var opacity = Signal.of(1f, "button opacity");
        var clicks = new AtomicInteger();
        var button = ActionButtonWidget.of("Apply", clicks::incrementAndGet)
                .style(s -> s.opacity(opacity::get).paddingInline(4))
                .fixedSize(130, 32).testTag("action").repaintBoundary(true);
        var editor = TextInput.of("Title").fixedSize(220, 36).testTag("editor");
        var root = ColumnWidget.create().gap(12).children(button, editor);
        var area = new Rect(0, 0, 960, 680);
        try (var app = HeadlessTestPlatform.create(new Size(960, 680), 1, Color.WHITE);
             var tools = DevToolsSession.attach(app.runtime(), (_, _, _, _, _) -> true, root)) {
            app.mount(tools.rootWidget());
            assertFalse(tools.isOpen());
            opacity.set(.75f);
            app.commit();
            assertTrue(tools.telemetry().signals().isEmpty());
            var painter = new DevToolsOverlayPainter(tools);
            assertTrue(DisplayList.record(c -> painter.paintOverlay(c, area)).isEmpty());
            app.pressKey(PhysicalKey.F12, 0, null);
            assertTrue(tools.isOpen());
            app.pressKey(PhysicalKey.D, KeyEvent.ALT | KeyEvent.SHIFT, null);
            assertFalse(tools.isOpen());
            app.pressKey(PhysicalKey.D, KeyEvent.ALT | KeyEvent.SHIFT, null);
            assertTrue(tools.isOpen());
            tools.setPickerActive(true);
            app.commit();
            var bounds = app.requireByTestTag("action").bounds();
            app.movePointer(bounds.centerX(), bounds.centerY(), PointerKind.MOUSE);
            assertSame(button, tools.hovered());
            app.click(bounds.centerX(), bounds.centerY());
            assertSame(button, tools.selected());
            assertEquals(0, clicks.get());
            assertNotNull(button.lastLayoutConstraints());
            assertTrue(button.isRepaintBoundary());
            var sample = button.inspectStyles().stream().filter(s -> s.key() == StyleKey.OPACITY)
                    .findFirst().orElseThrow();
            assertEquals(StyleOrigin.APPLICATION, sample.origin());
            assertTrue(sample.dynamic());
            assertEquals(.75f, sample.targetValue());
            assertEquals(.75f, sample.presentedValue());
            assertTrue(DisplayList.record(c -> painter.paintOverlay(c, area)).commandCount() >= 3);
            assertTrue(app.renderPNG(SceneRenderResources.EMPTY).length > 1000);
            tools.setPickerActive(true);
            app.commit();
            var field = app.requireByTestTag("editor").bounds();
            app.movePointer(field.centerX(), field.centerY(), PointerKind.MOUSE);
            app.click(field.centerX(), field.centerY());
            assertSame(editor, tools.selected());
            assertNull(app.runtime().lastFailure());
        }
    }
}
