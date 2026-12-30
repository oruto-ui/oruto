package org.glavo.oruto.core.tests;

import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests transactional ControllerAttachment handoff, rollback on failed replace, dual-mount rejection, and thread checks.
@NotNullByDefault
final class ControllerAttachmentHandoffTest {
    /// Widget that throws during onMount to trigger a replace rollback.
    @NotNullByDefault
    private static final class ExplodingWidget extends Widget {
        @Override protected void onMount() {
            throw new IllegalStateException("Simulated attach failure");
        }
    }

    @Test
    void switchHandoffTransfersScrollControllerWithoutDetach() {
        var key = Signal.of("a");
        var controller = new ScrollController();
        var branchA = ScrollViewWidget.of(BoxWidget.create().fixedSize(200, 1000)).verticalController(controller);
        var branchB = ScrollViewWidget.of(BoxWidget.create().fixedSize(200, 1200)).verticalController(controller);

        var sw = SwitchWidget.of(key, k -> k.equals("a") ? branchA : branchB);
        var runtime = new UIRuntime();
        runtime.mount(sw);
        runtime.commitFrame(0);
        assertTrue(controller.isAttached());

        key.set("b");
        assertDoesNotThrow(() -> runtime.commitFrame(16_000_000L));
        assertTrue(controller.isAttached(), "Retiring Branch A must not detach Branch B");
        controller.jumpTo(123);
        assertEquals(123, branchB.verticalScrollPosition().offset(), 0.01);
        runtime.close();
    }

    @Test
    void failedReplaceRollsBackControllerToPreviousOwner() {
        var key = Signal.of("a");
        var controller = new ScrollController();
        var branchA = ScrollViewWidget.of(BoxWidget.create().fixedSize(200, 1000)).verticalController(controller);

        var sw = SwitchWidget.of(key, k -> k.equals("a") ? branchA : ColumnWidget.create().children(
                ScrollViewWidget.of(BoxWidget.create().fixedSize(200, 1000)).verticalController(controller),
                new ExplodingWidget()
        ));
        var runtime = new UIRuntime();
        runtime.mount(sw);
        runtime.commitFrame(0);
        assertTrue(controller.isAttached());

        key.set("b");
        assertThrows(IllegalStateException.class, () -> runtime.commitFrame(16_000_000L));
        assertTrue(controller.isAttached(), "Rollback must preserve Branch A's attachment");
        controller.jumpTo(77);
        assertEquals(77, branchA.verticalScrollPosition().offset(), 0.01);
        runtime.close();
    }

    @Test
    void concurrentDualMountInSameTreeThrows() {
        var controller = new ScrollController();
        var root = ColumnWidget.create().children(
                ScrollViewWidget.of(TextWidget.of("1")).verticalController(controller),
                ScrollViewWidget.of(TextWidget.of("2")).verticalController(controller)
        );
        var runtime = new UIRuntime();
        runtime.mount(root);
        assertThrows(IllegalStateException.class, () -> runtime.commitFrame(0));
        runtime.close();
    }

    @Test
    void foreignThreadMutationWhileAttachedThrows() throws InterruptedException {
        var controller = new ScrollController();
        var sv = ScrollViewWidget.of(BoxWidget.create().fixedSize(200, 1000)).verticalController(controller);
        var runtime = new UIRuntime();
        runtime.mount(sv);
        runtime.commitFrame(0);

        var failure = new AtomicReference<@Nullable Throwable>();
        var thread = Thread.ofPlatform().start(() -> {
            try {
                controller.jumpTo(10);
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        thread.join();
        assertInstanceOf(IllegalStateException.class, failure.get());
        runtime.close();
    }
}
