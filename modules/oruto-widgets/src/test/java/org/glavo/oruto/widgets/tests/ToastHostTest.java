package org.glavo.oruto.widgets.tests;
import org.glavo.oruto.core.toast.ToastController;
import org.glavo.oruto.core.toast.ToastRequest;

import org.jetbrains.annotations.*;
import static org.glavo.oruto.core.input.PhysicalKey.*;
import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.time.Duration;
import org.junit.jupiter.api.Test;


/// Deterministic desktop interactions.
@NotNullByDefault
final class ToastHostTest {
    /// Creates a fixed logical viewport.
    private static HeadlessTestPlatform host() {
        return HeadlessTestPlatform.create(new Size(420, 320), 1, Color.WHITE);
    }

    /// Pauses on hover and keyboard focus without expiring queued items.
    @Test void countdown() {
        try (var app = host()) {
            var queue = new ToastController();
            var body = BoxWidget.create();
            app.mount(ToastHostWidget.of(queue, body).maxVisible(1), Environment.empty().with(org.glavo.oruto.core.widgets.TextWidget.FONTS, TestFonts.chain()));
            assertSame(queue, body.environment().get(ToastHostWidget.CONTROLLER));
            queue.show(ToastRequest.success("First").durationMillis(500));
            var calls = new AtomicInteger();
            queue.show(ToastRequest.info("Second").action("Undo", calls::incrementAndGet));
            app.commit();
            assertEquals(0, app.runtime().activeTickers());
            assertNull(app.findByRoleAndName(SemanticRole.STATUS, "Second"));
            var card = requireNonNull(app.findByRoleAndName(SemanticRole.STATUS, "First")).bounds();
            app.movePointer(card.centerX(), card.centerY(), PointerKind.MOUSE);
            app.advanceTime(Duration.ofSeconds(1));
            assertEquals(2, queue.activeToasts().peek().size());
            app.movePointer(1, 1, PointerKind.MOUSE);
            assertEquals(0, app.runtime().activeTickers());
            app.advanceTime(Duration.ofMillis(520));
            app.commit();
            assertEquals(1, queue.activeToasts().peek().size());
            app.pressKey(TAB, 0, null);
            app.advanceTime(Duration.ofSeconds(5));
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "Undo")));
            assertEquals(1, calls.get());
            assertTrue(queue.activeToasts().peek().isEmpty());
            assertEquals(0, app.runtime().activeTickers());
        }
    }

    /// Sticky alerts stay idle and can be dismissed manually.
    @Test void stickyAlert() {
        try (var app = host()) {
            var queue = new ToastController();
            queue.show(ToastRequest.warning("Warning").durationMillis(0));
            app.mount(ToastHostWidget.of(queue, BoxWidget.create()));
            assertNotNull(app.findByRoleAndName(SemanticRole.ALERT, "Warning"));
            assertEquals(0, app.runtime().activeTickers());
            app.click(requireNonNull(app.findByRoleAndName(SemanticRole.BUTTON, "×")));
            assertTrue(queue.activeToasts().peek().isEmpty());
        }
    }

    /// TOP_END mirrors to the left edge under RTL and updates card background on live theme switch.
    @Test void rtlPlacementAndLiveThemeSwitch() {
        var theme = org.glavo.oruto.base.reactive.Signal.of(org.glavo.oruto.theme.Themes.light());
        var queue = new ToastController();
        queue.show(ToastRequest.info("Notice").durationMillis(0));
        var hostWidget = ToastHostWidget.of(queue, BoxWidget.create()).position(ToastPosition.TOP_END);
        var root = new org.glavo.oruto.core.component.EnvironmentProvider(
                Environment.empty()
                        .with(org.glavo.oruto.theme.Theme.KEY, org.glavo.oruto.theme.Theme.dynamic(theme))
                        .with(Environment.TEXT_DIRECTION, org.glavo.oruto.text.TextDirection.RTL),
                hostWidget);
        try (var app = host()) {
            app.mount(root);
            var card = requireNonNull(app.findByRoleAndName(SemanticRole.STATUS, "Notice"));
            assertTrue(card.bounds().centerX() < 210f, "Expected TOP_END mirrored left in RTL: " + card.bounds());
            app.runtime().runEventBatch(() -> theme.set(org.glavo.oruto.theme.Themes.dark()));
            app.commit();
            assertNull(app.runtime().lastFailure());
            assertNotNull(app.findByRoleAndName(SemanticRole.STATUS, "Notice"));
        }
    }
}
