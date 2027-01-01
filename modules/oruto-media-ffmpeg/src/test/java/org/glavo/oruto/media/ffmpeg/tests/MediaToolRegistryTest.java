package org.glavo.oruto.media.ffmpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.media.MediaSource;
import org.glavo.oruto.media.ffmpeg.FFmpegMediaToolProvider;
import org.glavo.oruto.media.pipeline.AudioWaveform;
import org.glavo.oruto.media.pipeline.FrameExtractRequest;
import org.glavo.oruto.media.pipeline.MediaInfo;
import org.glavo.oruto.media.pipeline.TranscodeProgress;
import org.glavo.oruto.media.pipeline.TranscodeRequest;
import org.glavo.oruto.media.pipeline.VideoExportConfig;
import org.glavo.oruto.media.pipeline.VideoExportSession;
import org.glavo.oruto.media.pipeline.WaveformExtractRequest;
import org.glavo.oruto.media.spi.MediaToolAvailability;
import org.glavo.oruto.media.spi.MediaToolCapabilities;
import org.glavo.oruto.media.spi.MediaToolProvider;
import org.glavo.oruto.media.spi.MediaToolRegistry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/// Verifies ServiceLoader discovery, priority ordering, and explicit AOT registration for MediaToolRegistry.
@NotNullByDefault
final class MediaToolRegistryTest {
    @AfterEach
    void cleanup() {
        MediaToolRegistry.clearRegistered();
    }

    /// Discovers FFmpegMediaToolProvider via ServiceLoader and orders explicit overrides deterministically.
    @Test
    void discoversAndSortsProviders() {
        var discovered = MediaToolRegistry.discover();
        assertTrue(discovered.stream().anyMatch(p -> FFmpegMediaToolProvider.ID.equals(p.id())));

        MediaToolRegistry.register(stub("zeta", 500));
        MediaToolRegistry.register(stub("alpha", 500));
        MediaToolRegistry.register(stub("low", 10));

        var ordered = MediaToolRegistry.discover();
        assertEquals("alpha", ordered.get(0).id());
        assertEquals("zeta", ordered.get(1).id());
        assertEquals("ffmpeg", ordered.get(2).id());
        assertEquals("low", ordered.get(3).id());
        assertEquals("alpha", MediaToolRegistry.selectBest().id());
        assertSame(ordered.get(0), MediaToolRegistry.select("alpha"));
    }

    private static MediaToolProvider stub(String id, int priority) {
        return new MediaToolProvider() {
            @Override public String id() { return id; }
            @Override public int priority() { return priority; }
            @Override public MediaToolAvailability probeAvailability() {
                return new MediaToolAvailability(true, "1.0", null, MediaToolCapabilities.ALL);
            }
            @Override public MediaInfo probe(MediaSource source, CancellationToken token) throws IOException {
                throw new UnsupportedOperationException();
            }
            @Override public @Nullable byte[] extractCoverArt(MediaSource source, CancellationToken token) {
                throw new UnsupportedOperationException();
            }
            @Override public @Unmodifiable List<PixelBuffer> extractFrames(FrameExtractRequest req, CancellationToken tok) {
                throw new UnsupportedOperationException();
            }
            @Override public AudioWaveform extractWaveform(WaveformExtractRequest req, CancellationToken tok) {
                throw new UnsupportedOperationException();
            }
            @Override public void transcode(TranscodeRequest req, @Nullable Consumer<TranscodeProgress> cb,
                                            CancellationToken tok) {
                throw new UnsupportedOperationException();
            }
            @Override public VideoExportSession openVideoExport(VideoExportConfig cfg, CancellationToken tok) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
