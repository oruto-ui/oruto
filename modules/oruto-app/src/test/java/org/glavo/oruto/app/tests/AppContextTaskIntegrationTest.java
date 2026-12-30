package org.glavo.oruto.app.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.task.TaskDispatchers;
import org.glavo.oruto.core.task.UITask;
import org.glavo.oruto.core.widgets.TextWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies {@code AppContext} automatically injects {@link TaskDispatchers#KEY} backed by virtual threads.
@NotNullByDefault
final class AppContextTaskIntegrationTest {
    @Test
    void appContextInjectsVirtualThreadTaskDispatchersIntoManagedWindow() throws Exception {
        var isVirtual = new AtomicBoolean();
        var taskRef = new AtomicReference<@Nullable UITask<String>>();
        var finished = new CountDownLatch(1);
        var config = AppLaunchConfig.builder("TaskTest", new Size(200, 120))
                .platform("headless")
                .backend("cpu")
                .build();

        OrutoApp.runHeadless(config, ctx -> new Component() {
            @Override
            protected Widget build(BuildContext cx) {
                assertNotNull(cx.environment().get(TaskDispatchers.KEY),
                        "AppContext must inject TaskDispatchers.KEY automatically");
                var task = cx.runTask(tcx -> {
                    isVirtual.set(Thread.currentThread().isVirtual());
                    tcx.updateProgress(1, 1);
                    finished.countDown();
                    return "ok";
                });
                taskRef.set(task);
                return TextWidget.bind(() -> String.valueOf(task.valueSignal().get()));
            }
        }, ctx -> {});

        assertTrue(finished.await(5, TimeUnit.SECONDS));
        assertTrue(isVirtual.get(), "Default background worker should run on a Java 25 virtual thread");
        assertNotNull(taskRef.get());
    }
}
