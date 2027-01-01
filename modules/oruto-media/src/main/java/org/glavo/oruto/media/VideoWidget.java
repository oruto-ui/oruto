package org.glavo.oruto.media;

import org.glavo.oruto.spi.host.WakeLockCapability;
import org.glavo.oruto.spi.host.WakeLockHandle;
import org.glavo.oruto.spi.host.WakeLockKind;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.spi.nativeview.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/// Presents a borrowed player without polling its playback clock.
@NotNullByDefault
public final class VideoWidget extends Widget implements OverlayPainter {
    /// Natural size before metadata arrives.
    private static final Size FALLBACK = new Size(320, 180);
    /// Playback session owned by the caller.
    private final MediaPlayer player;
    /// Centering and scaling policy.
    private ImageFit fit = ImageFit.CONTAIN;
    /// Frame and poster reconstruction filter.
    private ImageSampling sampling = ImageSampling.LINEAR;
    /// Letterbox fill, or null for transparency.
    private @Nullable Brush background = Brush.solid(Color.BLACK);
    /// Image shown before the first frame.
    private @Nullable ImageHandle poster;
    /// Allows the last unmount to suspend playback.
    private boolean pauseOnUnmount = true;
    /// Opt-in automatic pause when scrolled completely outside effective viewport.
    private boolean pauseWhenOffscreen;
    /// True only when playback was paused by offscreen visibility tracking.
    private boolean pausedByOffscreen;
    /// Detaches this mount from frame delivery.
    private @Nullable Runnable detach;

    /// Platform child for direct video presentation.
    private @Nullable NativeViewHandle nativeSlot;
    /// Optional geometry-only mirror.
    private @Nullable NativeViewHandle nativeMirror;
    /// Removes the post-layout placement observer.
    private @Nullable Runnable removeEmbedding;

    /// Creates a view without opening or starting the player.
    public static VideoWidget of(MediaPlayer player) { return new VideoWidget(player); }

    /// Borrows the session for presentation.
    private VideoWidget(MediaPlayer player) { this.player = Objects.requireNonNull(player); }

    /// Session presented by this view.
    public MediaPlayer player() { return player; }

    /// Current video and poster fit.
    public ImageFit fit() { return fit; }

    /// Changes centering and scaling without affecting layout.
    public VideoWidget fit(ImageFit value) {
        checkMutation();
        if (fit != value) {
            fit = Objects.requireNonNull(value);
            if (nativeSlot != null) player.updateNativeFit(this);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Current reconstruction filter.
    public ImageSampling sampling() { return sampling; }

    /// Selects the reconstruction filter.
    public VideoWidget sampling(ImageSampling value) {
        checkMutation();
        if (sampling != value) {
            sampling = Objects.requireNonNull(value);
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Current letterbox fill.
    public @Nullable Brush background() { return background; }

    /// Sets the letterbox fill, or null for transparency.
    public VideoWidget background(@Nullable Brush value) {
        checkMutation();
        if (!Objects.equals(background, value)) {
            background = value;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Optional image shown until the first frame of each source.
    public @Nullable ImageHandle poster() { return poster; }

    /// Replaces or clears the poster without taking ownership.
    public VideoWidget poster(@Nullable ImageHandle value) {
        checkMutation();
        if (!Objects.equals(poster, value)) {
            poster = value;
            markDirty(DirtyDomain.PAINT);
        }
        return this;
    }

    /// Whether this view permits automatic pause.
    public boolean pauseOnUnmount() { return pauseOnUnmount; }

    /// Allows pausing when the last view unmounts and the player enables pause when hidden.
    public VideoWidget pauseOnUnmount(boolean value) {
        checkMutation();
        pauseOnUnmount = value;
        return this;
    }

    /// Whether playback automatically pauses while this view is completely offscreen.
    public boolean pauseWhenOffscreen() {
        return pauseWhenOffscreen;
    }

    /// Enables or disables automatic pause/resume driven by effective-viewport visibility.
    public VideoWidget pauseWhenOffscreen(boolean enabled) {
        checkMutation();
        if (pauseWhenOffscreen == enabled) return this;
        pauseWhenOffscreen = enabled;
        pausedByOffscreen = false;
        onEffectiveViewportChanged(enabled ? this::handleEffectiveViewport : null);
        return this;
    }

    /// Pauses active playback when clipped offscreen and resumes when visible again.
    private void handleEffectiveViewport(EffectiveViewport viewport) {
        if (!pauseWhenOffscreen || player.isClosed()) return;
        if (viewport.visibilityRatio() <= 0f) {
            if (player.state().peek() == MediaState.PLAYING) {
                pausedByOffscreen = true;
                player.pause();
            }
        } else if (pausedByOffscreen) {
            pausedByOffscreen = false;
            player.play();
        }
    }

    /// Coalesces frame notifications and watches metadata separately from playback state.
    @Override protected void onMount() {
    super.onMount();
        var ui = environment().get(Environment.UI_EXECUTOR);
        var mount = mountId();
        var pending = new AtomicBoolean();
        detach = player.attach(environment().get(WindowHostSession.CURRENT), () -> {
            if (pending.compareAndSet(false, true)) ui.execute(() -> {
                pending.set(false);
                if (isMounted() && mount.equals(mountId())) markDirty(DirtyDomain.PAINT);
            });
        }, this::detachNative, this::attachNative);
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        wakeLocks = session == null ? null : session.platformHost().queryCapability(WakeLockCapability.class);
        if (wakeLocks != null) {
            var playback = new org.glavo.oruto.base.reactive.EffectScope();
            mountScope().onDispose(playback::close);
            mountScope().onDispose(this::releaseWakeLock);
            playback.effect(this::updateWakeLock);
        }
        watchLayout(player.videoSize()::get);
        watchPaint(player.state()::get);
        watchPaint(player.backendIdSignal()::get);
        attachNative();
    }

    /// Binds a fresh platform child when the selected backend needs one.
    private void attachNative() {
        @Nullable var session = environment().get(WindowHostSession.CURRENT);
        if (session == null || player.isClosed() || player.nativeHostEngine() == null) return;
        @Nullable var provider = session.nativeViews();
        if (provider == null) return;
        var config = new NativeViewSlotConfig(semanticName(), background == null, NativeViewSlotKind.VIDEO);
        nativeSlot = provider.createNativeViewSlot(config);
        @Nullable var mirror = session.nativeViewMirror();
        if (mirror != null) nativeMirror = mirror.createNativeViewSlot(config);
        removeEmbedding = session.observeEmbedding(this::syncNativePlacement);
        player.attachNative(this, nativeSlot);
    }

    /// Projects the committed scroll clip and modal barrier into physical window coordinates.
    private void syncNativePlacement() {
        if (nativeSlot == null) return;
        @Nullable var hits = runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(this, null);
        float scale = Objects.requireNonNull(environment().get(WindowHostSession.CURRENT)).surfaceScaleFactor();
        var bounds = entry == null ? IntRect.EMPTY : PixelSnapper.snap(entry.worldBounds(), scale);
        var clip = entry == null ? IntRect.EMPTY
                : PixelSnapper.snap(entry.clipBounds().intersect(entry.worldBounds()), scale);
        var state = player.state().peek();
        var placement = new NativeViewPlacement(bounds, clip, scale,
                !clip.isEmpty() && state != MediaState.IDLE && state != MediaState.CLOSED,
                hits != null && entry != null && hits.isBlocked(this, null));
        nativeSlot.updatePlacement(placement);
        if (nativeMirror != null) nativeMirror.updatePlacement(placement);
    }

    /// Stops notifications before pausing. Nested reconciliation must defer reactive writes.
    @Override protected void onUnmount() {
        pausedByOffscreen = false;
        wakeLocks = null;
        releaseWakeLock();
        if (detach == null) return;
        try {
            detachNative();
        } finally {
            detach.run();
            detach = null;
            pauseIfHidden();
        }
    }

    /// Releases only the platform child, preserving the mount and playback intent.
    @SuppressWarnings("try")
    private void detachNative() {
        @Nullable var remove = removeEmbedding;
        removeEmbedding = null;
        try (@Nullable var mirror = nativeMirror; @Nullable var slot = nativeSlot) {
            nativeSlot = nativeMirror = null;
            try {
                if (remove != null) remove.run();
            } finally {
                if (slot != null) player.detachNative(this);
            }
        }
    }

    /// Nested removals defer playback changes until the new tree is published.
    private void pauseIfHidden() {
        if (pauseOnUnmount && player.config().pauseWhenHidden() && player.state().peek() == MediaState.PLAYING) {
            var ui = runtime();
            if (ui.isClosed() || ui.currentPhase() == CommitPhase.POST_COMMIT_EFFECTS) player.pauseIfHidden();
            else ui.scheduleAfterCommit(player::pauseIfHidden);
        }
    }

    /// Prefers decoded dimensions over the default video viewport.
    private Size naturalSize() {
        var size = player.videoSize().peek();
        return size.isEmpty() ? FALLBACK : size;
    }

    /// Preserves aspect ratio where both constraint intervals permit it.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var natural = naturalSize();
        float w = natural.width(), h = natural.height();
        float min = Math.max(constraints.minWidth() / w, constraints.minHeight() / h);
        float max = Math.min(constraints.maxWidth() / w, constraints.maxHeight() / h);
        float scale = Math.min(max, Math.max(min, 1));
        var size = constraints.constrain(new Size(w * scale, h * scale));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Maps intrinsic dimensions to the current writing axes.
    @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline == cx.writingMode().isVertical() ? naturalSize().height() : naturalSize().width();
    }

    /// Centers the full source, allowing overflow for cover and native sizing.
    private Rect fitRect(Rect area, Size source) {
        if (fit == ImageFit.FILL) return area;
        float sx = area.width() / source.width(), sy = area.height() / source.height();
        float scale = fit == ImageFit.NONE ? 1 : fit == ImageFit.CONTAIN ? Math.min(sx, sy) : Math.max(sx, sy);
        float w = source.width() * scale, h = source.height() * scale;
        return new Rect(area.x() + (area.width() - w) / 2, area.y() + (area.height() - h) / 2, w, h);
    }

    /// Composites the latest frame or poster over the letterbox fill.
    @Override public void paintOverlay(Canvas canvas, Rect area) {
        if (area.isEmpty()) return;
        if (background != null) canvas.fillRect(area, background);
        long revision = player.frameRevision();
        @Nullable var image = poster;
        if (revision == 0 && image == null) return;
        var dest = fitRect(area, revision == 0 ? Objects.requireNonNull(image).intrinsicSize() : naturalSize());
        if (dest.width() > area.width() || dest.height() > area.height()) {
            canvas.withClip(area, clipped -> draw(clipped, dest, revision, image));
        } else {
            draw(canvas, dest, revision, image);
        }
    }

    /// Draws the selected plane using a single sampling policy.
    private void draw(Canvas canvas, Rect dest, long revision, @Nullable ImageHandle image) {
        if (revision > 0) canvas.drawExternalSurface(player.surfaceChannel().viewId(), revision, dest, sampling, 1f);
        else if (image != null) canvas.drawImage(image.imageId(), dest, null, sampling, 1f);
    }

    /// Exposes the non-interactive viewport as visual content.
    @Override public SemanticRole semanticRole() { return SemanticRole.IMAGE; }

    /// Uses the explicit accessible name when present.
    @Override public String semanticName() { return Objects.requireNonNullElse(super.semanticName(), "Video"); }

    /// Whether active video keeps the display awake.
    private boolean keepAwake = true;
    /// Available only while mounted in a supporting host.
    private @Nullable WakeLockCapability wakeLocks;
    /// Independent lease for this view.
    private @Nullable WakeLockHandle playbackLock;

    /// Enables idle inhibition for playing video. Enabled by default.
    public VideoWidget keepScreenAwakeWhilePlaying(boolean enabled) {
        keepAwake = enabled;
        if (wakeLocks != null) updateWakeLock();
        return this;
    }

    /// Tracks stream selection even if the backend retains its previous video dimensions.
    private void updateWakeLock() {
        var state = player.state().get();
        var size = player.videoSize().get();
        var tracks = player.tracks().get();
        boolean hasVideo = !size.isEmpty();
        boolean listed = false;
        for (var track : tracks) {
            if (track.kind() == MediaTrackKind.VIDEO) {
                if (!listed) hasVideo = false;
                listed = true;
                hasVideo |= track.selected();
            }
        }
        if (wakeLocks != null && keepAwake && state == MediaState.PLAYING && hasVideo) {
            if (playbackLock == null) playbackLock = wakeLocks.acquire(WakeLockKind.DISPLAY, "Video playback");
        } else releaseWakeLock();
    }

    /// Releases only this view's lease.
    private void releaseWakeLock() {
        if (playbackLock != null) playbackLock.close();
        playbackLock = null;
    }
}
