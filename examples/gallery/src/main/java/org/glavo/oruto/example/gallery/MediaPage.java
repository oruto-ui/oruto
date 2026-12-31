package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.*;
import org.glavo.oruto.media.*;
import org.glavo.oruto.media.spi.*;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.List;
import java.util.function.Function;

import static org.glavo.oruto.example.gallery.GalleryComponents.*;

/// A self-contained preview and a live comparison of installed playback engines.
@NotNullByDefault
final class MediaPage extends Component {
    /// Desktop diagnostic without native types in the browser classpath.
    @NotNullByDefault
    record Probe(boolean ok, String message) {}

    /// Gallery notifications and language.
    private final GalleryState state;
    /// Service discovery host.
    private final PlatformHost host;
    /// Owner of the optional file dialog.
    private final WindowSurface window;
    /// Desktop-only path validation.
    private final @Nullable Function<String, Probe> probe;
    /// Available installations can change after a successful probe.
    private final Signal<Integer> revision = Signal.of(0);
    /// Active viewport scaling.
    private final Signal<ImageFit> fit = Signal.of(ImageFit.CONTAIN);

    /// Uses the host's playback providers alongside an independent manual clock.
    MediaPage(GalleryState state, PlatformHost host, WindowSurface window, @Nullable Function<String, Probe> probe) {
        this.state = state;
        this.host = host;
        this.window = window;
        this.probe = probe;
    }

    /// Centered inline group.
    private static FlexWidget row() {
        return FlexWidget.create(FlexDirection.INLINE).gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// A silent PCM timeline allows switching the offline preview to a real audio decoder.
    private static MediaSource timeline() {
        int bytes = 30 * 8000;
        var wav = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN);
        wav.putInt(0x46464952).putInt(36 + bytes).putInt(0x45564157).putInt(0x20746d66).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(8000).putInt(8000)
                .putShort((short) 1).putShort((short) 8).putInt(0x61746164).putInt(bytes);
        java.util.Arrays.fill(wav.array(), 44, wav.capacity(), (byte) 128);
        return MediaSource.ofBytes(wav.array(), "audio/wav");
    }

    /// Advances the offline source at 30 fps only while its session is playing.
    @Override protected Widget build(BuildContext cx) {
        var m = state.messages();
        var preview = SyntheticMediaBackend.builder().duration(Duration.ofSeconds(30)).videoSize(640, 360)
                .frameRate(30).tracks(
                        new MediaTrack("v", MediaTrackKind.VIDEO, m.mediaPreview(), null, true, 640, 360, 30, 0, 0, "rgba"),
                        new MediaTrack("a", MediaTrackKind.AUDIO, "PCM", null, true, 0, 0, 0, 8000, 1, "pcm"),
                        new MediaTrack("s", MediaTrackKind.SUBTITLE, "English", "en", false, 0, 0, 0, 0, 0, "text")).build();
        var player = MediaPlayer.create(MediaPlayerConfig.builder().explicitProvider(preview).build(), host,
                cx.environment().get(Environment.UI_EXECUTOR));
        var ui = cx.runtime();
        cx.scope().onDispose(() -> {
            if (ui.isClosed()) player.close();
            else ui.scheduleAfterCommit(player::close);
        });
        var view = MediaPlayerWidget.of(player).pauseOnUnmount(false);
        var sample = timeline();
        Runnable reset = () -> {
            if (!player.backendId().equals(preview.id())) player.switchBackend(preview);
            player.open(sample);
            player.seekTo(Duration.ZERO);
        };
        ui.scheduleAfterCommit(() -> { if (isMounted()) reset.run(); });
        cx.runtime().addTicker(cx.scope(), new FrameTicker() {
            /// Last submitted frame timestamp.
            private long last;
            /// No frame requests during pause or native playback.
            @Override public boolean isActive() {
                boolean active = player.backendId().equals(preview.id()) && player.state().peek() == MediaState.PLAYING;
                if (!active) last = 0;
                return active;
            }
            /// Keep elapsed time independent of the display refresh rate.
            @Override public void tick(long now) {
                if (last == 0 || now - last > 250_000_000) last = now;
                if (now - last >= 33_333_333) {
                    preview.lastSession().advance(Duration.ofNanos(now - last));
                    last = now;
                }
            }
        });
        var backends = SwitchWidget.of(revision, ignored -> {
            var items = new java.util.ArrayList<Widget>();
            items.add(fieldLabel(m.mediaBackend()));
            items.add(backend(player, preview));
            for (var provider : MediaBackendRegistry.available(host)) items.add(backend(player, provider));
            return row().children(items.toArray(Widget[]::new));
        });
        var modes = row().children(fieldLabel(m.mediaFit()), mode(view, ImageFit.CONTAIN, m.mediaContain()),
                mode(view, ImageFit.COVER, m.mediaCover()), mode(view, ImageFit.FILL, m.mediaFill()),
                mode(view, ImageFit.NONE, m.mediaNone()));
        var url = styledInput(TextInput.create().placeholder(m.mediaUrl()));
        Runnable open = () -> {
            try {
                var uri = URI.create(url.text().strip());
                if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) {
                    state.notifyUser(m.mediaUrl());
                    return;
                }
                play(player, MediaSource.of(uri));
            } catch (IllegalArgumentException ignored) {
                state.notifyUser(m.mediaUrl());
            }
        };
        var fields = new java.util.ArrayList<Widget>();
        fields.add(FlexLayoutData.grow(1).applyTo(url.onSubmit(open)));
        fields.add(ActionButtonWidget.of(m.mediaOpen(), open));
        if (probe != null) fields.add(ActionButtonWidget.of(m.mediaFile(), () -> {
            @Nullable var dialogs = environment().get(Environment.FILE_DIALOG);
            if (dialogs == null) {
                state.notifyUser(m.dkNoPicker());
                return;
            }
            var filter = new FileFilter(m.navMedia(), List.of("mp4", "mov", "mkv", "webm", "mp3", "wav", "m4a"));
            dialogs.showFileDialog(window, FileDialogRequest.open(m.mediaFile(), filter)).whenCompleteAsync((files, error) -> {
                if (!isMounted()) return;
                if (error != null) state.notifyUser(m.dkPickerFailed());
                else if (!files.isEmpty()) play(player, MediaSource.of(files.getFirst()));
            }, environment().get(Environment.UI_EXECUTOR));
        }));
        var inputs = row().children(fields.toArray(Widget[]::new));
        var content = ColumnWidget.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        var header = pageHeader(m.navMedia(), "640 × 360  ·  30 fps  ·  00:30", ActionButtonWidget.of(m.mediaPreview(), reset));
        var panel = surfaceCard(ColumnWidget.create().gap(10).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(backends, boundText(() -> {
                    var caps = player.capabilitiesSignal().get();
                    return player.backendIdSignal().get() + "   ·   " + m.mediaSeek() + flag(caps.seeking())
                            + m.mediaRate() + flag(caps.variablePlaybackRate()) + m.mediaStep() + flag(caps.frameStepping());
                }, 13, 500, true), modes, inputs));
        var viewport = BoxWidget.create().height(408).child(view);
        if (probe == null) return content.children(header, viewport, panel);
        return content.children(header, viewport, panel, diagnostics(m, probe));
    }

    /// Human-readable boolean capability.
    private static String flag(boolean value) { return value ? " ✓    " : " —    "; }

    /// Loads external sources on a compatible installed engine.
    private void play(MediaPlayer player, MediaSource source) {
        if (player.backendId().equals("synthetic")) {
            var target = MediaBackendRegistry.available(host).stream().filter(p -> p.supportsSource(source)).findFirst();
            if (target.isEmpty() || !player.switchBackend(target.get())) {
                state.notifyUser(state.messages().mediaUnavailable());
                return;
            }
        }
        player.open(source);
        player.play();
    }

    /// Preserves time and play intent across engine handoff.
    private Widget backend(MediaPlayer player, MediaBackendProvider provider) {
        return new FilterChip(Signal.computed(() -> player.backendIdSignal().get().equals(provider.id())), provider.id(),
                () -> player.switchBackend(provider));
    }

    /// Changes the image transform without reopening the source.
    private Widget mode(MediaPlayerWidget view, ImageFit value, String title) {
        return new FilterChip(Signal.computed(() -> fit.get() == value), title, () -> {
            fit.set(value);
            view.fit(value);
        });
    }

    /// A successful probe refreshes backend discovery without resetting the player.
    /// Wrapped in a collapsed Disclosure so the primary playback view remains uncluttered.
    private Widget diagnostics(StudioMessages m, Function<String, Probe> action) {
        var path = styledInput(TextInput.create().placeholder(m.mediaPath()));
        var status = Signal.of(new Probe(true, ""));
        var apply = ActionButtonWidget.of(m.mediaProbe(), () -> {
            var result = action.apply(path.text());
            status.set(result);
            if (result.ok()) revision.set(revision.peek() + 1);
        });
        var body = ColumnWidget.create().gap(8).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(row().children(FlexLayoutData.grow(1).applyTo(path), apply),
                        SwitchWidget.of(status, result -> result.message().isEmpty() ? BoxWidget.create()
                                : staticBadge(result.message(), result.ok() ? Tone.POSITIVE : Tone.NEGATIVE)));
        return surfaceCard(org.glavo.oruto.widgets.DisclosureWidget.of("libmpv · " + m.mediaProbe(), body)
                .keepMounted(true).initiallyExpanded(false));
    }
}
