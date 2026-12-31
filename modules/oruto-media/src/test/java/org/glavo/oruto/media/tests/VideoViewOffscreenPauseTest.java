package org.glavo.oruto.media.tests;

import java.nio.file.Path;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.media.MediaPlayer;
import org.glavo.oruto.media.MediaPlayerConfig;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.MediaState;
import org.glavo.oruto.media.VideoWidget;
import org.glavo.oruto.media.spi.SyntheticMediaBackend;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies opt-in {@link VideoWidget#pauseWhenOffscreen(boolean)} driven by effective viewport visibility.
@NotNullByDefault
final class VideoViewOffscreenPauseTest {
    /// Scrolling a playing VideoWidget offscreen pauses playback and scrolling it back resumes it.
    @Test void pausesOffscreenAndResumesWhenVisible() {
        var backend = SyntheticMediaBackend.builder().videoSize(160, 90).build();
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(300, 200), true, true));
             var player = MediaPlayer.create(MediaPlayerConfig.builder().explicitProvider(backend).build(), null, Runnable::run);
             var ui = new UIRuntime();
             var session = new WindowHostSession(host, window, ui, (surface, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var view = VideoWidget.of(player).pauseWhenOffscreen(true);
            var scroll = new ScrollViewWidget(FlexWidget.create(FlexDirection.BLOCK).children(
                    view,
                    BoxWidget.create().fixedSize(200f, 500f)));
            session.mount(scroll);
            ui.commitFrame(0L);

            player.open(MediaSource.of(Path.of("test.mp4")));
            player.play();
            assertEquals(MediaState.PLAYING, player.state().peek());

            // Scroll video completely offscreen above viewport.
            scroll.scrollTo(0d, 300d);
            ui.commitFrame(16_000_000L);
            assertEquals(MediaState.PAUSED, player.state().peek());

            // Scroll back into view -> resumes automatically.
            scroll.scrollTo(0d, 0d);
            ui.commitFrame(32_000_000L);
            assertEquals(MediaState.PLAYING, player.state().peek());
        }
    }
}
