package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Checks platform bindings and synchronous presentation barriers.
@NotNullByDefault
final class SystemAppearanceAndHibernateTest {
    /// Single listener shared by all windows.
    @NotNullByDefault
    private static final class Host extends WindowHostSessionTest.Host implements SystemAppearanceCapability {
        /// Current subscription.
        private @Nullable Consumer<SystemAppearance> listener;
        /// Initial preferences.
        private SystemAppearance value = new SystemAppearance(ColorScheme.DARK, true, true, null, 1.0f, true, false);
        /// Always cancels.
        private final FileDialogCapability picker = (owner, request) -> CompletableFuture.completedFuture(List.of());

        /// Only provides appearance and picker services.
        @Override public <C> @Nullable C queryCapability(Class<C> type) {
            if (type == SystemAppearanceCapability.class) return type.cast(this);
            return type == FileDialogCapability.class ? type.cast(picker) : null;
        }

        /// Reads platform state.
        @Override public SystemAppearance currentAppearance() { return value; }

        /// Replaces the observer.
        @Override public void setListener(@Nullable Consumer<SystemAppearance> callback) { listener = callback; }
    }

    /// Records frame ownership across the synchronization point.
    @NotNullByDefault
    private static final class Recorder implements SurfacePresenter {
        /// Thread of the first presentation.
        private @Nullable Thread owner;
        /// Successful presentations.
        private int count;
        /// Hibernation barriers.
        private int trims;

        /// Initial and reactivated frames must both be complete.
        @Override public boolean present(Surface surface, Scene scene,
                                         @Nullable org.glavo.oruto.scene.composition.EvaluatedPose pose,
                                         @Nullable org.glavo.oruto.base.geometry.DamageRegion damage,
                                         long presentationId) {
            if (owner == null) owner = Thread.currentThread();
            assertSame(owner, Thread.currentThread());
            assertNull(damage);
            count++;
            return true;
        }

        /// The previous submission must have retired.
        @Override public void hibernate() {
            assertSame(owner, Thread.currentThread());
            assertEquals(1, count);
            trims++;
        }
    }

    /// A second window cannot take over the first window's subscription.
    @Test
    void appearanceOverrides() {
        var host = new Host();
        var root = TextInput.of("notes");
        var other = TextInput.create();
        var observed = new AtomicReference<SystemAppearance>();
        assertNull(Environment.empty().get(Environment.FILE_DIALOG));
        try (var session = new WindowHostSession(host, host, new UIRuntime(), (_, _, _, _, _) -> true,
                new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            session.setAppearanceListener(observed::set);
            session.mount(root);
            var id = root.mountId();
            assertSame(host.picker, root.environment().get(Environment.FILE_DIALOG));
            assertTrue(root.environment().get(Environment.HIGH_CONTRAST));
            assertTrue(root.environment().get(Environment.REDUCED_MOTION));
            try (var second = new WindowHostSession(host, new WindowHostSessionTest.Host(), new UIRuntime(),
                    (_, _, _, _, _) -> true, new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                second.mount(other, Environment.empty().with(Environment.REDUCED_MOTION, false)
                        .with(Environment.HIGH_CONTRAST, false));
                assertFalse(other.environment().get(Environment.REDUCED_MOTION));
                assertFalse(other.environment().get(Environment.HIGH_CONTRAST));
            }
            host.value = SystemAppearance.DEFAULT;
            Objects.requireNonNull(host.listener).accept(host.value);
            session.commit();
            assertEquals(host.value, observed.get());
            assertEquals(id, root.mountId());
            assertEquals(host.value, root.environment().get(Environment.SYSTEM_APPEARANCE));
            assertFalse(root.environment().get(Environment.HIGH_CONTRAST));
            assertFalse(root.environment().get(Environment.REDUCED_MOTION));
        }
        assertNull(host.listener);
    }

    /// Both presentation policies retain the same editor and selection.
    @Test
    void suspendAndResume() {
        for (var mode : RenderThreadingMode.values()) {
            var host = new Host();
            var recorder = new Recorder();
            var field = TextInput.of("notes");
            try (var session = new WindowHostSession(host, host, new UIRuntime(), recorder,
                    new ResourceLifecycleTracker(), mode)) {
                session.mount(field);
                var id = field.mountId();
                field.select(1, 3);
                session.onLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
                session.onLifecycleChanged(SurfaceLifecycleState.HIBERNATED);
                assertEquals(1, recorder.trims);
                assertEquals(mode == RenderThreadingMode.INLINE, recorder.owner == Thread.currentThread());
                session.commit();
                assertEquals(1, recorder.count);
                session.onLifecycleChanged(SurfaceLifecycleState.ACTIVE);
                session.commit();
                assertEquals(id, field.mountId());
                assertEquals("notes", field.text());
                assertEquals(1, field.selectionStartUTF16());
                assertEquals(3, field.selectionEndUTF16());
            }
            assertEquals(2, recorder.count);
        }
    }
}
