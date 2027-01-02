package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffold;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffoldWidget;
import org.glavo.oruto.theme.material3.component.M3BottomAppBarWidget;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3SnackbarController;
import org.glavo.oruto.theme.material3.component.M3SnackbarDuration;
import org.glavo.oruto.theme.material3.component.M3SnackbarHost;
import org.glavo.oruto.theme.material3.component.M3SnackbarHostWidget;
import org.glavo.oruto.theme.material3.component.M3SnackbarRequest;
import org.glavo.oruto.theme.material3.component.M3SnackbarResult;
import org.glavo.oruto.widgets.icon.Icon;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies M3SnackbarController FIFO queueing, CompletableFuture results, ActivityMode.HIDDEN timer
/// suspension, replaceCurrent behavior, and automatic bottom inset clearance above bars and FABs.
@NotNullByDefault
final class M3SnackbarHostTest {

    private static Environment env() {
        return Material3Theme.light().environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    @Test void fifoQueueTimeoutActionAndReplaceCurrent() {
        var controller = new M3SnackbarController();
        var host = M3SnackbarHostWidget.of(controller);

        try (var p = HeadlessTestPlatform.create(new Size(480f, 320f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(host, env());
            p.advanceTime(Duration.ofMillis(16));
            assertFalse(host.isOverlay(), "Idle snackbar host must not elevate as an overlay");

            var f1 = controller.show("First");
            var f2 = controller.show(M3SnackbarRequest.of("Second", "Undo").duration(M3SnackbarDuration.SHORT));
            p.advanceTime(Duration.ofMillis(16));
            assertTrue(host.isOverlay(), "Active snackbar host must elevate as an overlay");
            assertEquals("First", controller.current().peek().message());
            assertEquals(1, controller.queuedCount());
            assertFalse(f1.isDone());
            assertFalse(f2.isDone());

            // Advance past SHORT (4s) -> first auto-dismisses, second advances.
            p.advanceTime(Duration.ofSeconds(5));
            assertEquals(M3SnackbarResult.DISMISSED, f1.getNow(null));
            assertEquals("Second", controller.current().peek().message());
            assertEquals(0, controller.queuedCount());

            // Performing action resolves ACTION_PERFORMED and clears active.
            controller.performCurrentAction();
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(M3SnackbarResult.ACTION_PERFORMED, f2.getNow(null));
            assertNull(controller.current().peek());

            // replaceCurrent immediately dismisses active snackbar with DISMISSED.
            var f3 = controller.show(M3SnackbarRequest.of("Third").duration(M3SnackbarDuration.INDEFINITE));
            var f4 = controller.show(M3SnackbarRequest.of("Fourth").replaceCurrent(true));
            assertEquals(M3SnackbarResult.DISMISSED, f3.getNow(null));
            assertEquals("Fourth", controller.current().peek().message());
            assertFalse(f4.isDone());

            controller.clearQueue();
            controller.dismissCurrent();
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(M3SnackbarResult.DISMISSED, f4.getNow(null));
            assertNull(controller.current().peek());
            assertFalse(host.isOverlay(), "Snackbar host must drop overlay elevation once idle again");
        }
    }

    @Test void activityModeHiddenSuspendsAutoDismissTimer() {
        var controller = new M3SnackbarController();
        var host = M3SnackbarHostWidget.of(controller);
        var activity = ActivityWidget.of(ActivityMode.VISIBLE, host);

        try (var p = HeadlessTestPlatform.create(new Size(480f, 320f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(activity, env());
            p.advanceTime(Duration.ofMillis(16));

            var future = controller.show("Timed");
            p.advanceTime(Duration.ofSeconds(2));
            assertFalse(future.isDone());

            // Hide host -> timer suspends while hidden.
            activity.mode(ActivityMode.HIDDEN);
            p.advanceTime(Duration.ofSeconds(10));
            assertFalse(future.isDone(), "Auto-dismiss timer must pause while ActivityMode is HIDDEN");

            // Resume -> remaining ~2s completes dismissal.
            activity.mode(ActivityMode.VISIBLE);
            p.advanceTime(Duration.ofSeconds(1));
            assertFalse(future.isDone());
            p.advanceTime(Duration.ofSeconds(2));
            assertEquals(M3SnackbarResult.DISMISSED, future.getNow(null));
        }
    }

    @Test void adaptiveScaffoldProvidesAutomaticBottomInsetAboveNavBarAndFab() {
        var controller = new M3SnackbarController();
        var selected = Signal.of("home");
        var scaffold = (M3AdaptiveNavigationScaffoldWidget) M3AdaptiveNavigationScaffold.of(
                        List.of(
                                M3NavigationItem.of("home", "Home", Icon.of(StandardIcon.INFO).size(20f)),
                                M3NavigationItem.of("work", "Work", Icon.of(StandardIcon.CHECK).size(20f))),
                        selected, selected::set, org.glavo.oruto.core.widgets.Box::create)
                .fab(() -> M3Fab.of(Icon.of(StandardIcon.PLUS), "Add", () -> {}))
                .snackbarController(controller)
                .materialize();

        var safeEnv = env().with(Environment.SAFE_INSETS, new Rect(0f, 0f, 0f, 20f));
        try (var p = HeadlessTestPlatform.create(new Size(420f, 800f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(scaffold, safeEnv);
            p.advanceTime(Duration.ofMillis(16));
            // Classic bar (80) + safe bottom (20) + FAB (56 + 16) + gutter (16) = 188dp.
            assertEquals(188f, scaffold.snackbarBottomInset(), 0.5f);
            assertEquals(116f, M3BottomAppBarWidget.snackbarBottomInset(safeEnv, false), 0.5f);
            assertEquals(188f, M3BottomAppBarWidget.snackbarBottomInset(safeEnv, true), 0.5f);
            assertEquals(16f, env().get(M3SnackbarHost.M3_SNACKBAR_BOTTOM_INSET), 0.01f);
        }
    }
}
