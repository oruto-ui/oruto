package org.glavo.oruto.theme.spectrum2.tests;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/// Both standard spinner skins must advance for ten seconds on one retained commit.
@NotNullByDefault
final class IndependentCompositionTest {
    /// Advances a quarter turn per paint and checks actual retained output.
    @Test void bothSkins() {
        for (var env : new Environment[]{Environment.empty(), Environment.empty().with(Theme.KEY, Spectrum2Theme.light())}) {
            var time = new AtomicLong();
            try (var host = new VirtualOutputHost(time::get, 1)) {
                var surface = host.createWindow(new WindowDescriptor("Spin", new Size(64, 64), false, false));
                var ui = new UIRuntime();
                try (var session = new WindowHostSession(host, surface, ui, SurfacePresenter.of(new CPUSurfacePresenter()),
                        new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                    var spinner = SpinnerWidget.create();
                    session.mount(spinner, env);
                    long version = ui.commitVersion();
                    assertEquals(0, ui.activeTickers());
                    var pixels = surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE);
                    for (int i = 1; i <= 40; i++) {
                        time.addAndGet(250_000_000L);
                        host.drainPending();
                        var next = surface.lastPresentedPixels().toArray(ValueLayout.JAVA_BYTE);
                        assertFalse(Arrays.equals(pixels, next));
                        pixels = next;
                        assertEquals(version, ui.commitVersion());
                        assertEquals(version, session.presentedCommitVersion());
                        assertEquals(0, spinner.phase());
                    }
                    assertEquals(41, session.presentationCount());
                }
            }
        }
    }
}
