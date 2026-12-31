package org.glavo.oruto.widgets.tests;
import org.glavo.oruto.widgets.editor.TextAreaWidget;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.widgets.icon.StandardIcon;

/// Desktop productivity controls driven through routed input and semantic commands.
@NotNullByDefault
final class DesktopProductivityWidgetsTest {
    /// Creates an isolated headless window.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(600, 400), 1, Color.WHITE);
    }

    /// Returns the committed physical target.
    private static org.glavo.oruto.base.geometry.Rect bounds(HeadlessTestPlatform app, org.glavo.oruto.core.component.Widget widget) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot()).entry(widget, null)).worldBounds();
    }

    /// Verifies paging, dragging and adjustment commands.
    @Test void standaloneTrack() {
        try (var app = host()) {
            var offset = Signal.of(0d);
            var bar = ScrollBarWidget.horizontal(1000, 100, offset, offset::set);
            bar.testTag("track");
            app.mount(bar);
            app.click(450, 200);
            assertEquals(90, offset.peek());
            app.drag(80, 200, 500, 200, 5, PointerKind.MOUSE);
            assertTrue(offset.peek() > 600);
            app.performAction(app.requireByTestTag("track"), SemanticAction.SET_VALUE, 60d);
            app.performAction(app.requireByTestTag("track"), SemanticAction.INCREMENT);
            assertEquals(70, offset.peek());
            app.performAction(app.requireByTestTag("track"), SemanticAction.DECREMENT);
            assertEquals(60, offset.peek());
        }
    }

    /// Separates controlled updates from editing and limits visible growth.
    @Test void area() {
        try (var app = host()) {
            var source = Signal.of("");
            var changes = new AtomicInteger();
            var sends = new AtomicInteger();
            var area = TextAreaWidget.controlled(source, source::set).placeholder("Notes").maxLength(10)
                    .autoResize(2, 5).showCharacterCount(true).submitOnEnter(true)
                    .onSubmit(sends::incrementAndGet).onChange(v -> changes.incrementAndGet());
            app.mount(ColumnWidget.create().children(area));
            var editor = area.editor();
            assertEquals("Notes", editor.placeholder());
            assertEquals(0, editor.document().snapshot().length());
            float start = bounds(app, area).height();
            assertTrue(app.runtime().focusManager().requestFocus(new FocusTarget(editor), true));
            app.pressKey(A, 0, "a");
            app.pressKey(ENTER, 0, null);
            assertEquals(1, sends.get());
            assertEquals("a", source.peek());
            app.pressKey(ENTER, KeyEvent.SHIFT, null);
            assertEquals("a\n", source.peek());
            source.set("1\n2\n3\n4\n5");
            app.commit();
            app.commit();
            float full = bounds(app, area).height();
            assertTrue(full > start);
            assertEquals(2, changes.get());
            app.pressKey(ENTER, KeyEvent.SHIFT, null);
            app.pressKey(A, 0, "a");
            assertEquals(10, source.peek().length());
            assertEquals(full, bounds(app, area).height());
            area.readOnly(true);
            app.pressKey(BACKSPACE, 0, null);
            assertEquals(10, source.peek().length());
        }
    }

    /// Checks both standard and custom commands with badges.
    @Test void commands() {
        try (var app = host()) {
            var selected = Signal.of(false);
            var first = IconButtonWidget.of(StandardIcon.CHECK, "Pin", () -> selected.set(!selected.peek()))
                    .selected(selected).badgeDot(selected, Tone.ACCENT);
            var second = IconButtonWidget.custom((canvas, box, ink, stroke) ->
                    canvas.fillCircle(box.centerX(), box.centerY(), 3, org.glavo.oruto.scene.Brush.solid(ink)),
                    "Messages", () -> {}).badgeCount(Signal.ofInt(151), Tone.POSITIVE);
            app.mount(RowWidget.create().children(first, second));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Pin")));
            assertTrue(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Pin")).hasFlag(SemanticFlag.CHECKED));
            assertTrue(app.renderPNG(SceneRenderResources.EMPTY).length > 100);
        }
    }

    /// Backdrop and Escape restore focus while inner presses and vetoes preserve the dialog.
    @Test void modal() {
        try (var app = host()) {
            var inner = ActionButtonWidget.of("Inside");
            var modal = ModalWidget.of(inner);
            var trigger = ActionButtonWidget.of("Open", modal::open);
            app.mount(StackWidget.create().children(trigger, modal));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Open")));
            app.commit();
            var focus = app.runtime().focusManager();
            assertEquals(new FocusTarget(inner), focus.currentFocus());
            assertFalse(focus.requestFocus(new FocusTarget(trigger), true));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Inside")));
            assertTrue(modal.isOpen());
            app.pressKey(ESCAPE, 0, null);
            app.commit();
            assertFalse(modal.isOpen());
            assertEquals(new FocusTarget(trigger), focus.currentFocus());
            modal.open();
            app.commit();
            modal.onCloseRequest(() -> false);
            app.click(5, 5);
            assertTrue(modal.isOpen());
            modal.onCloseRequest(() -> true);
            app.click(5, 5);
            app.commit();
            assertFalse(modal.isOpen());
            assertEquals(new FocusTarget(trigger), focus.currentFocus());
        }
    }

    /// Static lightboxes can receive Escape without an interactive child.
    @Test void unframedLightbox() {
        try (var app = host()) {
            var visible = Signal.ofBoolean(true);
            var modal = ModalWidget.controlled(visible, visible::set, () -> BoxWidget.create().size(140, 100))
                    .framed(false).dismissOnBackdropClick(false);
            app.mount(StackWidget.create().children(modal));
            app.commit();
            app.click(5, 5);
            assertTrue(modal.isOpen());
            app.pressKey(ESCAPE, 0, null);
            assertFalse(modal.isOpen());
        }
    }

    /// Mirrors the end edge and passes outside presses through a nonmodal surface.
    @Test void drawers() {
        for (var dir : List.of(TextDirection.LTR, TextDirection.RTL)) try (var app = host()) {
            var body = ActionButtonWidget.of("Edit");
            var drawer = DrawerWidget.of("Settings", body).extent(200);
            var trigger = ActionButtonWidget.of("Open", drawer::open);
            app.mount(StackWidget.create().children(trigger, drawer), Environment.empty().with(Environment.TEXT_DIRECTION, dir));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Open")));
            app.commit();
            assertEquals(dir == TextDirection.RTL, bounds(app, body).centerX() < 300);
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Close")));
            app.commit();
            assertFalse(drawer.isOpen());
            assertEquals(new FocusTarget(trigger), app.runtime().focusManager().currentFocus());
            drawer.open();
            app.commit();
            app.pressKey(ESCAPE, 0, null);
            assertFalse(drawer.isOpen());
        }
        // VERTICAL_RL mirrors START/END horizontally just like RTL.
        try (var app = host()) {
            var body = ActionButtonWidget.of("Edit");
            var drawer = DrawerWidget.of("Settings", body).extent(200);
            var trigger = ActionButtonWidget.of("Open", drawer::open);
            app.mount(StackWidget.create().children(trigger, drawer), Environment.empty()
                    .with(Environment.WRITING_MODE, org.glavo.oruto.text.WritingMode.VERTICAL_RL));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Open")));
            app.commit();
            assertTrue(bounds(app, body).centerX() < 300);
            drawer.close();
            app.commit();
            assertFalse(drawer.isOpen());
        }
        // Reduced motion keeps drawer open/close immediate with zero lingering exit state.
        try (var app = host()) {
            var body = ActionButtonWidget.of("Edit");
            var drawer = DrawerWidget.of("Settings", body).extent(200);
            app.mount(StackWidget.create().children(drawer),
                    Environment.empty().with(Environment.REDUCED_MOTION, true));
            drawer.open();
            app.commit();
            assertTrue(drawer.isOpen());
            drawer.close();
            app.commit();
            assertFalse(drawer.isOpen());
        }
        try (var app = host()) {
            var clicks = new AtomicInteger();
            var drawer = DrawerWidget.of("Settings", BoxWidget.create()).modal(false).extent(180);
            var button = ActionButtonWidget.of("Outside", clicks::incrementAndGet);
            app.mount(StackWidget.create().children(button, drawer));
            drawer.open();
            app.commit();
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Outside")));
            assertFalse(drawer.isOpen());
            assertEquals(1, clicks.get());
        }
    }
}
