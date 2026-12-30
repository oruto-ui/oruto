package org.glavo.oruto.platform.android.tests;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.platform.android.AndroidActivityState;
import org.glavo.oruto.platform.android.AndroidPlatformHost;
import org.glavo.oruto.platform.android.AndroidPlatformHostProvider;
import org.glavo.oruto.platform.android.internal.AndroidHostTesting;
import org.glavo.oruto.platform.android.internal.AndroidNdk;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.NativeSurfaceKind;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.*;

/// Tests full `ANativeWindow` creation, padded-stride RGBA8 presentation, synchronous teardown barrier, and ABI parity.
@NotNullByDefault
final class AndroidSurfaceLifecycleTest {
    /// Verifies `ANativeWindow_Buffer` offsets, GraalVM foreign metadata parity, and provider discovery rules.
    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void abiLayoutMetadataAndProvider() throws Exception {
        assertEquals(0L, AndroidNdk.OFFSET_BUFFER_WIDTH);
        assertEquals(4L, AndroidNdk.OFFSET_BUFFER_HEIGHT);
        assertEquals(8L, AndroidNdk.OFFSET_BUFFER_STRIDE);
        assertEquals(12L, AndroidNdk.OFFSET_BUFFER_FORMAT);
        assertEquals(16L, AndroidNdk.OFFSET_BUFFER_BITS);
        assertEquals(16L, AndroidNdk.ARECT_LAYOUT.byteSize());

        String metaPath = "src/main/resources/META-INF/native-image/org.glavo.oruto/oruto-platform-android/reachability-metadata.json";
        assertEquals(AndroidNdk.metadata(), Files.readString(Path.of(metaPath)));

        var provider = new AndroidPlatformHostProvider();
        assertEquals("android", provider.id());
        assertEquals(PlatformHostKind.NATIVE, provider.kind());
        assertEquals(100, provider.priority());

        String prevOs = System.getProperty("os.name", "");
        var bridge = new MockAndroidHostBridge();
        try {
            System.setProperty("os.name", "Android");
            AndroidPlatformHost.detachBridge();
            assertFalse(provider.isAvailable());
            AndroidPlatformHost.attachBridge(bridge);
            assertTrue(provider.isAvailable());
        } finally {
            AndroidPlatformHost.detachBridge(bridge);
            System.setProperty("os.name", prevOs);
        }
    }

    /// Exercises launch -> create -> present (`stride * 4`) -> synchronous destroy barrier -> recreate with state preserved.
    @Test
    void surfaceLifecycleAndSynchronousDestroyBarrier() throws Exception {
        var ops = new FakeAndroidNativeOps();
        long ptr1 = 0x5001L;
        long ptr2 = 0x5002L;
        var win1 = ops.registerWindow(ptr1, 1080, 2400, 1152);
        var win2 = ops.registerWindow(ptr2, 2400, 1080, 2432);
        var bridge = new MockAndroidHostBridge();
        var host = AndroidHostTesting.withOverrides(ops, null, () -> new AndroidPlatformHost(bridge));
        var cpu = new CPUSurfacePresenter(org.glavo.oruto.scene.resource.SceneRenderResources.EMPTY, 1);
        var delegate = SurfacePresenter.of(cpu);
        var presenter = new SurfacePresenter() {
            @Override public boolean present(org.glavo.oruto.spi.surface.Surface surface,
                                             org.glavo.oruto.scene.tree.Scene scene,
                                             @Nullable org.glavo.oruto.base.geometry.Rect damage) {
                return delegate.present(surface, scene, damage);
            }

            @Override public boolean present(org.glavo.oruto.spi.surface.Surface surface,
                                             org.glavo.oruto.scene.tree.Scene scene,
                                             @Nullable org.glavo.oruto.base.geometry.DamageRegion damage) {
                return delegate.present(surface, scene, damage);
            }

            @Override public boolean present(org.glavo.oruto.spi.surface.Surface surface,
                                             org.glavo.oruto.scene.tree.Scene scene,
                                             @Nullable org.glavo.oruto.scene.composition.EvaluatedPose pose,
                                             @Nullable org.glavo.oruto.base.geometry.DamageRegion damage) {
                return delegate.present(surface, scene, pose, damage);
            }

            @Override public void hibernate() {
                ops.events.add("HIBERNATE");
                delegate.hibernate();
            }
        };

        var counterRef = new AtomicReference<@Nullable Signal<Integer>>();
        var rootRef = new AtomicReference<@Nullable BoxWidget>();
        var sessionRef = new AtomicReference<@Nullable WindowHostSession>();
        var windowRef = new AtomicReference<@Nullable WindowSurface>();
        var ready = new CountDownLatch(1);
        var failure = new AtomicReference<@Nullable Throwable>();
        var presents = new AtomicInteger();

        var uiThread = host.startUIThread(() -> {
            try {
                var counter = Signal.of(0);
                var root = BoxWidget.create();
                counterRef.set(counter);
                rootRef.set(root);
                var window = host.createWindow(new WindowDescriptor("App", new Size(360, 800), true, true));
                windowRef.set(window);
                try (var session = new WindowHostSession(host, window, new UIRuntime(), presenter,
                        new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                    sessionRef.set(session);
                    session.setBackgroundColor(new Color(ColorSpace.SRGB, 1f, 0f, 0f, 1f));
                    session.mount(root);
                    ready.countDown();
                    host.eventLoop().runLoop();
                }
            } catch (Throwable ex) {
                failure.set(ex);
                ready.countDown();
            }
        });

        try {
            assertTrue(ready.await(3_000L, TimeUnit.MILLISECONDS));
            assertNull(failure.get());
            var window = Objects.requireNonNull(windowRef.get());
            var session = Objects.requireNonNull(sessionRef.get());
            var root = Objects.requireNonNull(rootRef.get());
            var counter = Objects.requireNonNull(counterRef.get());

            // Before onSurfaceCreated: HIBERNATED, generation 0, 0 frames, 0 choreographer posts.
            assertEquals(SurfaceLifecycleState.HIBERNATED, window.lifecycleState());
            assertEquals(0L, window.surfaceGeneration());
            assertEquals(0, ops.choreographerPostCount.get());
            assertEquals(0, win1.postCount.get());

            var portraitInsets = new Rect(0f, 24f, 0f, 16f);
            host.onSurfaceCreated(ptr1, 1080, 2400, 3.0f, portraitInsets);
            assertTrue(ops.awaitChoreographerPosts(1, 2_000L));
            ops.triggerVsync(16_666_667L);
            awaitCondition(() -> win1.postCount.get() >= 1, 3_000L);

            assertEquals(1, win1.refCount.get());
            assertEquals(1L, window.surfaceGeneration());
            assertEquals(SurfaceLifecycleState.ACTIVE, window.lifecycleState());
            var handles = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class));
            assertEquals(NativeSurfaceKind.ANDROID_NATIVE_WINDOW, handles.nativeSurfaceKind());
            assertEquals(ptr1, handles.nativeHandle());
            assertEquals(0L, handles.nativeDisplayHandle());
            assertEquals(portraitInsets, queryOnLoop(host, () -> root.environment().get(Environment.SAFE_INSETS)));

            // Verify exact RGBA8_UNORM pixel placement using stridePixels = 1152 (4608 bytes/row).
            assertEquals(255, win1.channel(0, 0, 0));
            assertEquals(0, win1.channel(0, 0, 1));
            assertEquals(0, win1.channel(0, 0, 2));
            assertEquals(255, win1.channel(0, 0, 3));
            assertEquals(255, win1.channel(1079, 2399, 0));
            assertEquals(255, win1.channel(1079, 2399, 3));
            assertEquals(0, win1.channel(1080, 0, 0));
            assertEquals(0, win1.channel(1151, 2399, 3));

            // Mutate reactive state and verify it survives background destruction & recreation.
            runOnLoop(host, () -> counter.set(42));
            presents.set(win1.postCount.get());

            // Pause -> Resume without destroying the surface preserves surfaceGeneration == 1.
            host.onActivityLifecycle(AndroidActivityState.PAUSED);
            awaitCondition(() -> window.lifecycleState() == SurfaceLifecycleState.OCCLUDED, 2_000L);
            assertEquals(1L, window.surfaceGeneration());
            assertEquals(ptr1, handles.nativeHandle());
            host.onActivityLifecycle(AndroidActivityState.RESUMED);
            awaitCondition(() -> window.lifecycleState() == SurfaceLifecycleState.ACTIVE, 2_000L);
            assertEquals(1L, window.surfaceGeneration());
            assertTrue(ops.awaitChoreographerPosts(2, 2_000L));
            ops.triggerVsync(25_000_000L);
            awaitCondition(() -> win1.postCount.get() > presents.get(), 2_000L);

            // Synchronous destruction barrier must hibernate AND release ptr1 BEFORE returning.
            host.onSurfaceDestroyed();
            assertEquals(SurfaceLifecycleState.HIBERNATED, window.lifecycleState());
            assertEquals(0L, handles.nativeHandle());
            assertEquals(0, win1.refCount.get());
            int hibernateIdx = ops.events.indexOf("HIBERNATE");
            int releaseIdx = ops.events.indexOf("RELEASE:" + ptr1);
            assertTrue(hibernateIdx >= 0 && releaseIdx > hibernateIdx,
                    "Expected HIBERNATE before RELEASE in " + ops.events);
            assertEquals(42, queryOnLoop(host, counter::peek));

            // Recreate surface in landscape orientation with a new native pointer and stride 2432.
            int postsBefore = ops.choreographerPostCount.get();
            var landscapeInsets = new Rect(32f, 0f, 32f, 20f);
            host.onSurfaceCreated(ptr2, 2400, 1080, 3.0f, landscapeInsets);
            assertTrue(ops.awaitChoreographerPosts(postsBefore + 1, 2_000L));
            ops.triggerVsync(33_333_334L);
            awaitCondition(() -> win2.postCount.get() >= 1, 3_000L);

            assertEquals(1, win2.refCount.get());
            assertEquals(2L, window.surfaceGeneration());
            assertEquals(ptr2, handles.nativeHandle());
            assertEquals(landscapeInsets, queryOnLoop(host, () -> root.environment().get(Environment.SAFE_INSETS)));
            assertEquals(255, win2.channel(2399, 1079, 0));
            assertEquals(255, win2.channel(2399, 1079, 3));
            assertEquals(0, win2.channel(2400, 0, 0));
            assertEquals(42, queryOnLoop(host, counter::peek));
            assertTrue(session.presentedCommitVersion() > 0);
        } finally {
            host.close();
            uiThread.join(3_000L);
            assertFalse(uiThread.isAlive());
            assertNull(failure.get());
            assertEquals(0, win1.refCount.get());
            assertEquals(0, win2.refCount.get());
        }
    }

    /// Runs [action] synchronously on the Android host event loop thread.
    private static void runOnLoop(AndroidPlatformHost host, Runnable action) throws Exception {
        var done = new CountDownLatch(1);
        var error = new AtomicReference<@Nullable Throwable>();
        host.eventLoop().post(() -> {
            try {
                action.run();
            } catch (Throwable ex) {
                error.set(ex);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(3_000L, TimeUnit.MILLISECONDS));
        if (error.get() != null) throw new AssertionError(error.get());
    }

    /// Evaluates [supplier] synchronously on the Android host event loop thread.
    private static <T> T queryOnLoop(AndroidPlatformHost host, java.util.function.Supplier<T> supplier)
            throws Exception {
        var done = new CountDownLatch(1);
        var result = new AtomicReference<@Nullable T>();
        var error = new AtomicReference<@Nullable Throwable>();
        host.eventLoop().post(() -> {
            try {
                result.set(supplier.get());
            } catch (Throwable ex) {
                error.set(ex);
            } finally {
                done.countDown();
            }
        });
        assertTrue(done.await(3_000L, TimeUnit.MILLISECONDS));
        if (error.get() != null) throw new AssertionError(error.get());
        return Objects.requireNonNull(result.get());
    }

    /// Polls until [condition] holds or fails on timeout.
    private static void awaitCondition(java.util.function.BooleanSupplier condition, long timeoutMillis)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) {
                fail("Timed out waiting for condition after " + timeoutMillis + "ms");
            }
            Thread.sleep(2L);
        }
    }
}
