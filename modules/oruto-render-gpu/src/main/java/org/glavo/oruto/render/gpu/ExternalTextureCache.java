package org.glavo.oruto.render.gpu;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.spi.external.*;
import org.glavo.oruto.spi.gpu.*;
import java.util.*;

/// Per-renderer external textures. Static atlas budgets are independent of video traffic.
@NotNullByDefault
final class ExternalTextureCache {
    /// Device and retirement queue shared with the renderer.
    private final PagedAtlasCache atlas;
    /// One current texture per surface.
    private final Map<ExternalSurfaceId, Entry> entries = new HashMap<>();
    /// Tracks referenced slots during complete scene traversals.
    private final Set<ExternalSurfaceId> seen = new HashSet<>();
    /// Native handles waiting for this submission's fence.
    private final ArrayList<Runnable> releases = new ArrayList<>();
    /// Dirty offscreen 3D passes scheduled to execute before the main 2D UI pass.
    private final ArrayList<Pending3d> pending3d = new ArrayList<>();
    /// Pending 3D revisions promoted only after frame submission succeeds.
    private final Map<ExternalSurfaceId, Long> pending3dRevisions = new HashMap<>();
    /// Current sampled resource and optional companion depth buffer for 3D surfaces.
    @NotNullByDefault
    record Entry(GpuTexture texture, boolean premultiplied, long revision, @Nullable ImportedTexture imported,
                 @Nullable Runnable callback, @Nullable GpuTexture depth) {}
    /// One queued offscreen 3D render pass executed inside the frame encoder.
    @NotNullByDefault
    record Pending3d(Gpu3dSurfaceProducer producer, GpuTexture color, GpuTexture depth) {}

    /// Uses the caller's queue.
    ExternalTextureCache(PagedAtlasCache atlas) { this.atlas = atlas; }

    /// Returns and clears all queued 3D passes for the current frame submission.
    List<Pending3d> drainPending3d() {
        if (pending3d.isEmpty()) return List.of();
        var copy = List.copyOf(pending3d);
        pending3d.clear();
        return copy;
    }

    /// Updates a stable allocation or replaces its native import.
    @Nullable Entry resolve(ExternalSurfaceId id, @Nullable GpuExternalSurface source) {
        seen.add(id);
        @Nullable var old = entries.get(id);
        if (source == null) {
            if (old != null) retire(entries.remove(id), true);
            return null;
        }
        Entry next;
        if (source instanceof GpuExternalSurface.PixelSurface pixel) {
            var f = pixel.frame();
            boolean reuse = old != null && old.imported == null && old.depth == null
                    && old.texture.width() == f.width()
                    && old.texture.height() == f.height() && old.texture.format() == f.format();
            if (reuse && old.revision == f.revision()) return old;
            var texture = reuse ? old.texture : atlas.device.createTexture(new GpuTextureDescriptor(f.width(), f.height(),
                    f.format(), GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.COPY_DST.mask(), "External surface"));
            try {
                if (!reuse || old.revision + 1 != f.revision() || f.dirtyRects().isEmpty())
                    texture.uploadRegion(0, 0, f.width(), f.height(), f.pixels(), f.strideBytes());
                else for (var r : f.dirtyRects()) {
                    long offset = (long) r.y() * f.strideBytes() + (long) r.x() * f.format().bytesPerPixel();
                    texture.uploadRegion(r.x(), r.y(), r.width(), r.height(), f.pixels().asSlice(offset), f.strideBytes());
                }
            } catch (RuntimeException | Error failure) {
                if (!reuse) texture.close();
                throw failure;
            }
            next = new Entry(texture, f.premultipliedAlpha(), f.revision(), null, null, null);
        } else if (source instanceof GpuExternalSurface.Rendered3d r3d) {
            if (!atlas.device.capabilities().supports3dDepthPass()) {
                if (old != null) retire(entries.remove(id), true);
                return null;
            }
            boolean reuse = old != null && old.depth != null
                    && old.texture.width() == r3d.width() && old.texture.height() == r3d.height();
            if (reuse && old.revision == r3d.revision()) return old;
            GpuTexture color = reuse ? old.texture : atlas.device.createTexture(new GpuTextureDescriptor(
                    r3d.width(), r3d.height(), GpuTextureFormat.RGBA8_UNORM,
                    GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.SAMPLED.mask(), "3D surface color"));
            GpuTexture depth;
            if (reuse) {
                depth = Objects.requireNonNull(old.depth);
            } else {
                try {
                    depth = atlas.device.createTexture(new GpuTextureDescriptor(
                            r3d.width(), r3d.height(), GpuTextureFormat.DEPTH32_FLOAT,
                            GpuTextureUsage.DEPTH_ATTACHMENT.mask(), "3D surface depth"));
                } catch (RuntimeException | Error failure) {
                    color.close();
                    throw failure;
                }
            }
            pending3d.add(new Pending3d(r3d.producer(), color, depth));
            pending3dRevisions.put(id, r3d.revision());
            // Keep the previously committed revision until submission succeeds so failures retry next frame.
            long committed = reuse ? old.revision : Long.MIN_VALUE;
            next = new Entry(color, true, committed, null, null, depth);
        } else {
            var f = ((GpuExternalSurface.SharedSurface) source).frame();
            boolean reuse = old != null && old.imported != null && old.imported.descriptor().equals(f.descriptor());
            if (reuse && old.revision == f.revision()) {
                // A retained mailbox issues a fresh lease for each replay. Keep only the cached one.
                if (old.callback != f.onGpuRelease() && f.onGpuRelease() != null) f.onGpuRelease().run();
                return old;
            }
            @Nullable ImportedTexture imported;
            try {
                imported = reuse ? old.imported : tryImport(f);
            } catch (RuntimeException | Error failure) {
                if (f.onGpuRelease() != null) f.onGpuRelease().run();
                throw failure;
            }
            if (imported == null) return fallback(id, f);
            next = new Entry(imported.texture(), f.premultipliedAlpha(), f.revision(), imported, f.onGpuRelease(), null);
        }
        entries.put(id, next);
        if (old != null) retire(old, old.texture != next.texture);
        return next;
    }

    /// A valid handle may be incompatible with the selected backend or physical adapter.
    private @Nullable ImportedTexture tryImport(ExternalSharedFrame frame) {
        @Nullable var api = atlas.device.queryCapability(SharedTextureImportCapability.class);
        if (api == null || !api.supportsSharedImport() || api.handleKind() != frame.descriptor().kind()) return null;
        try {
            return api.importSharedTexture(frame.descriptor());
        } catch (IllegalStateException | UnsupportedOperationException failure) {
            if (frame.pixelFallback() == null || atlas.device.isLost()) throw failure;
            return null;
        }
    }

    /// Falls back to an upload of the exact leased revision on incompatible devices.
    private @Nullable Entry fallback(ExternalSurfaceId id, ExternalSharedFrame frame) {
        try {
            return resolve(id, frame.pixelFallback() == null ? null
                    : new GpuExternalSurface.PixelSurface(frame.pixelFallback().get()));
        } finally {
            if (frame.onGpuRelease() != null) frame.onGpuRelease().run();
        }
    }

    /// Retires frame leases separately from reused handles.
    private void retire(Entry entry, boolean close) {
        if (close) {
            releases.add(entry.imported == null ? entry.texture::close : entry.imported::close);
            if (entry.depth != null) releases.add(entry.depth::close);
        }
        if (entry.callback != null) releases.add(entry.callback);
    }

    /// A clipped replay cannot prove that an omitted slot was removed.
    void sweep() {
        if (entries.isEmpty()) return;
        var it = entries.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!seen.contains(entry.getKey())) {
                retire(entry.getValue(), true);
                it.remove();
            }
        }
    }

    /// Promotes queued 3D surface revisions once the command buffer submits successfully.
    void commitSubmitted() {
        if (pending3dRevisions.isEmpty()) return;
        for (var e : pending3dRevisions.entrySet()) {
            @Nullable Entry current = entries.get(e.getKey());
            if (current != null && current.depth != null) {
                entries.put(e.getKey(), new Entry(current.texture, current.premultiplied,
                        e.getValue(), current.imported, current.callback, current.depth));
            }
        }
        pending3dRevisions.clear();
    }

    /// Enqueues all releases behind the last possible read.
    void finish(long fence) {
        pending3d.clear();
        pending3dRevisions.clear();
        for (int i = 0; i < releases.size(); i++)
            atlas.tracker.retireOwned(atlas.device.primaryQueue(), fence, releases.get(i));
        releases.clear();
        seen.clear();
    }

    /// Drops all renderer-owned references.
    void purge(long fence) {
        for (var entry : entries.values()) retire(entry, true);
        entries.clear();
        finish(fence);
    }
}
