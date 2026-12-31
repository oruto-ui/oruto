package org.glavo.oruto.media.tests;

import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.SyntheticMediaBackend;
import java.nio.file.Path;
import java.time.Duration;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Real view lifecycle with a synchronous synthetic player.
@NotNullByDefault
class VideoViewWakeLockTest {
    /// Playback, explicit opt-out, end and disposal release independent leases.
    @Test void playback() {
        var backend = SyntheticMediaBackend.builder().videoSize(160, 90).build();
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(400, 300), true, true));
             var player = MediaPlayer.create(MediaPlayerConfig.builder().explicitProvider(backend).build(), null, Runnable::run);
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var view = VideoWidget.of(player);
            session.mount(view);
            player.open(MediaSource.of(Path.of("test.mp4")));
            player.play();
            assertTrue(host.isDisplayAwakeInhibited());
            player.pause();
            assertFalse(host.isDisplayAwakeInhibited());
            player.play();
            view.keepScreenAwakeWhilePlaying(false);
            assertFalse(host.isDisplayAwakeInhibited());
            view.keepScreenAwakeWhilePlaying(true);
            assertTrue(host.isDisplayAwakeInhibited());
            backend.lastSession().advance(Duration.ofSeconds(60));
            assertFalse(host.isDisplayAwakeInhibited());
            player.open(MediaSource.of(Path.of("other.mp4")));
            player.play();
            assertTrue(host.isDisplayAwakeInhibited());
            session.close();
            assertFalse(host.isDisplayAwakeInhibited());
        }
    }
}
