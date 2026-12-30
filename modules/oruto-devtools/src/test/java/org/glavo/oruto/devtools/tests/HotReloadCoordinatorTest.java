package org.glavo.oruto.devtools.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.devtools.ui.DevToolsOverlayPainter;
import org.glavo.oruto.scene.DisplayList;
import java.util.stream.IntStream;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.test.HeadlessTestPlatform;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Cross-generation state and asset callback lifetime.
@NotNullByDefault
class HotReloadCoordinatorTest {
    /// Hit geometry and inspector outlines share a fractional floating origin at a million rows.
    @Test void floatingOrigin() {
        var data = Signal.of(IntStream.range(0, 1_000_000).boxed().toList());
        var list = VirtualListWidget.of(data, i -> i, (value, index) -> BoxWidget.create().height(50)
                .hitTestPolicy(HitTestPolicy.OPAQUE), 50);
        double offset = 999_990 * 50d + 0.375;
        list.verticalScrollPosition().jumpTo(offset);
        try (var test = HeadlessTestPlatform.create(new Size(400, 240), 1, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (surface, scene, damage) -> true, list)) {
            test.mount(session.rootWidget());
            assertEquals(offset, list.verticalScrollPosition().offset());
            assertEquals(0.375, list.scrollTranslationY());
            var row = Objects.requireNonNull(list.realizedItem(999_992));
            var hits = Objects.requireNonNull(test.runtime().lastHitTestSnapshot());
            var bounds = Objects.requireNonNull(hits.entry(row, null)).worldBounds();
            assertEquals(99.625, bounds.y());
            assertSame(row, Objects.requireNonNull(hits.hitTest(40, 110, PointerKind.MOUSE)).widget());
            session.select(row);
            var painter = new DevToolsOverlayPainter(session);
            var overlay = DisplayList.record(canvas -> painter.paintOverlay(canvas, new Rect(0, 0, 400, 240)));
            assertEquals(bounds.maxY() + 1, overlay.bounds().maxY());
        }
    }

    /// Remount restores absolute travel even when child placement uses a floating origin.
    @Test void virtualRemount() {
        var data = Signal.of(IntStream.range(0, 1000).boxed().toList());
        Supplier<Widget> factory = () -> VirtualListWidget.of(data, i -> i, (value, index) -> BoxWidget.create().height(40), 40);
        try (var test = HeadlessTestPlatform.create(new Size(400, 240), 1, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (surface, scene, damage) -> true, factory)) {
            test.mount(session.rootWidget());
            var old = (VirtualListWidget<?>) session.appRoot();
            old.scrollTo(12000.625);
            test.commit();
            session.triggerHotRemount();
            test.commit();
            test.commit();
            var next = (VirtualListWidget<?>) session.appRoot();
            assertNotSame(old, next);
            assertEquals(12000.625, next.scrollOffset());
            assertEquals(0.625, next.scrollTranslationY());
        }
    }

    /// Rebuilt controls share only tagged state.
    @Test void transfer() throws Exception {
        var rows = new java.util.ArrayList<ScrollViewWidget>();
        var value = Signal.of("saved");
        Supplier<Widget> factory = () -> {
            var editor = TextInput.create().testTag("name").fixedSize(380, 48);
            var viewport = ScrollViewWidget.of(editor);
            rows.add(viewport);
            value.set("initial");
            return viewport.testTag("scroll");
        };
        try (var test = HeadlessTestPlatform.create(new Size(800, 400), 1, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (surface, scene, damage) -> true, factory)) {
            var root = session.rootWidget();
            test.mount(root);
            session.reload().registry().register(root.mountScope(), "caption", value::peek, value::set);
            value.set("edited");
            var old = rows.getFirst();
            old.scrollTo(12.5, 4.75);
            var focus = test.runtime().focusManager();
            assertTrue(focus.requestFocus(new FocusTarget(old.children().getFirst()), true));
            Thread.startVirtualThread(() -> session.reload().onClassesRedefined(Set.of("DemoWidget"))).join();
            assertEquals(1, rows.size());
            test.commit();
            assertEquals(1, session.reload().reloadCount());
            assertEquals(2, rows.size());
            var next = rows.getLast();
            assertFalse(old.isMounted());
            assertTrue(next.isMounted());
            assertEquals("edited", value.peek());
            assertEquals(12.5, next.scrollX());
            assertEquals(4.75, next.scrollY());
            assertSame(next.children().getFirst(), Objects.requireNonNull(focus.currentFocus()).widget());
            session.triggerHotRemount();
            test.commit();
            assertEquals(2, session.reload().reloadCount());
        }
    }

    /// A burst produces one UI callback. Closing cancels posted work and releases the directory.
    @Test void assetWatcher(@TempDir Path directory) throws Exception {
        var queue = new LinkedBlockingQueue<Runnable>();
        var count = new AtomicInteger();
        try (var test = HeadlessTestPlatform.create(new Size(720, 400), 1, Color.WHITE);
             var session = DevToolsSession.attach(test.runtime(), (surface, scene, damage) -> true, TextInput::create)) {
            test.mount(session.rootWidget(), Environment.empty().with(Environment.UI_EXECUTOR, queue::add));
            session.reload().watchAssets(directory, count::incrementAndGet);
            var file = directory.resolve("sample.txt");
            Files.writeString(file, "one");
            Files.writeString(file, "two");
            var callback = Objects.requireNonNull(queue.poll(5, TimeUnit.SECONDS));
            assertEquals(0, count.get());
            callback.run();
            assertEquals(1, count.get());
            assertNull(queue.poll(200, TimeUnit.MILLISECONDS));
            Files.writeString(file, "three");
            var cancelled = Objects.requireNonNull(queue.poll(5, TimeUnit.SECONDS));
            session.reload().close();
            cancelled.run();
            assertEquals(1, count.get());
        }
    }

    /// Calling remount on an empty container slot is a safe no-op.
    @Test void remountEmptySlotNoOp() {
        try (var test = HeadlessTestPlatform.create(new Size(320, 240), 1, Color.WHITE);
             var coordinator = new org.glavo.oruto.devtools.reload.HotReloadCoordinator(
                     test.runtime(), new org.glavo.oruto.core.component.ContainerWidget(), TextInput::create)) {
            assertDoesNotThrow(coordinator::remount);
            assertEquals(0, coordinator.reloadCount());
        }
    }
}
