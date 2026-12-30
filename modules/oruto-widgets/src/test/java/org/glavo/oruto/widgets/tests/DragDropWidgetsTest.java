package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.dnd.DragActivation;
import org.glavo.oruto.core.dnd.DragDataKey;
import org.glavo.oruto.core.dnd.DragPreview;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.widgets.DraggableWidget;
import org.glavo.oruto.widgets.DropIndicator;
import org.glavo.oruto.widgets.DropZoneWidget;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

/// Headless widget tests for {@link DraggableWidget}, {@link DropZoneWidget}, and composite widget remount safety.
@NotNullByDefault
final class DragDropWidgetsTest {
    /// Typed card payload key.
    private static final DragDataKey<String> CARD = DragDataKey.of("card");

    /// Sends a mouse sample against the active headless platform.
    private static void pointer(HeadlessTestPlatform app, PointerAction action, float x, float y) {
        var ui = app.runtime();
        int button = action == PointerAction.DOWN || action == PointerAction.UP ? 1 : 0;
        int buttons = action == PointerAction.DOWN || action == PointerAction.MOVE ? 1 : 0;
        ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, action,
                x, y, buttons, 0f, 0f, false, button, buttons, 0,
                0L, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// Returns committed world bounds for a widget.
    private static Rect bounds(HeadlessTestPlatform app, Widget widget) {
        return requireNonNull(requireNonNull(app.runtime().lastHitTestSnapshot()).entry(widget, null)).worldBounds();
    }

    /// The wrapper forwards stationary activation to its retained drag source.
    @Test void longPressActivation() {
        try (var app = HeadlessTestPlatform.create(new Size(200, 100), 1f, Color.WHITE)) {
            var draggable = DraggableWidget.of(BoxWidget.create().fixedSize(80, 48), CARD, "Task")
                    .activation(DragActivation.LONG_PRESS);
            app.mount(draggable);
            var source = draggable.children().getFirst();
            var rect = bounds(app, source);
            pointer(app, PointerAction.DOWN, rect.centerX(), rect.centerY());
            var drag = app.runtime().dragManager();
            app.advanceTime(Duration.ofMillis(499));
            assertNull(drag.activeSource());
            app.advanceTime(Duration.ofMillis(1));
            assertSame(source, drag.activeSource());
            drag.cancel();
            assertFalse(app.runtime().inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// Verifies Draggable dimming, DropZone hover highlight, insertion indicator, and typed drop callback.
    @Test void draggableDimAndDropZoneHighlight() {
        for (Theme theme : new Theme[]{Themes.light(), Themes.dark()}) {
            for (TextDirection dir : new TextDirection[]{TextDirection.LTR, TextDirection.RTL}) {
                try (var app = HeadlessTestPlatform.create(new Size(480, 240), 1f, Color.WHITE)) {
                    var dropped = new AtomicReference<@Nullable String>();
                    var draggable = DraggableWidget.of(BoxWidget.create().fixedSize(80, 48), CARD, "Task 1")
                            .preview(DragPreview.label("Task 1"));
                    var zone = DropZoneWidget.of(BoxWidget.create().fixedSize(120, 64), CARD)
                            .orientation(FlexDirection.BLOCK)
                            .indicator(DropIndicator.AFTER)
                            .onDrop((value, event) -> dropped.set(value));

                    var root = new EnvironmentProvider(
                            Environment.empty()
                                    .with(Theme.KEY, theme)
                                    .with(Environment.TEXT_DIRECTION, dir),
                            RowWidget.create().gap(16).children(draggable, zone));
                    app.mount(root);

                    Widget host = draggable.children().getFirst();
                    Rect s = bounds(app, host);
                    Rect z = bounds(app, zone);

                    pointer(app, PointerAction.DOWN, s.centerX(), s.centerY());
                    pointer(app, PointerAction.MOVE, z.centerX(), z.centerY());
                    app.commit();

                    assertTrue(zone.isDragOver().peek());
                    assertEquals(DraggableWidget.DRAGGING_OPACITY, host.presented(StyleKey.OPACITY), 0.01f);
                    assertNotNull(app.runtime().lastScene());

                    pointer(app, PointerAction.UP, z.centerX(), z.centerY());
                    app.commit();

                    assertEquals("Task 1", dropped.get());
                    assertFalse(zone.isDragOver().peek());
                    assertEquals(1f, host.presented(StyleKey.OPACITY), 0.01f);
                    assertEquals(0, app.runtime().activeTickers());
                }
            }
        }
    }

    /// Composite widgets holding caller-supplied children survive mount -> unmount -> remount cycles.
    @Test void compositeWidgetsRemountCleanly() {
        var widgets = java.util.List.<Widget>of(
                DraggableWidget.of(BoxWidget.create().fixedSize(40, 24), CARD, "d"),
                DropZoneWidget.of(BoxWidget.create().fixedSize(40, 24), CARD),
                org.glavo.oruto.widgets.TextFieldWidget.of("hello").clearable(true),
                org.glavo.oruto.widgets.FormFieldWidget.of("Name", BoxWidget.create().fixedSize(40, 20)),
                org.glavo.oruto.widgets.DisclosureWidget.of("More", BoxWidget.create().fixedSize(40, 20)),
                org.glavo.oruto.widgets.AccordionWidget.of(java.util.List.of(
                        org.glavo.oruto.widgets.AccordionItem.of("a", "One", BoxWidget.create().fixedSize(40, 20)))),
                org.glavo.oruto.widgets.EmptyStateWidget.of("Empty", "None")
                        .primaryAction(org.glavo.oruto.widgets.ActionButtonWidget.of("Retry")),
                org.glavo.oruto.widgets.InlineAlertWidget.of(org.glavo.oruto.widgets.Tone.INFORMATIVE, "Notice")
                        .action("Fix", () -> {}));
        for (var widget : widgets) {
            for (int i = 0; i < 2; i++) {
                try (var app = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
                    app.mount(widget);
                    assertTrue(widget.isMounted());
                    assertNull(app.runtime().lastFailure());
                }
                assertFalse(widget.isMounted());
            }
        }
    }
}
