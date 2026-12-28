package org.glavo.oruto.render.gpu;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shelf-packed texture pages shared by renderers on one device. Keys identify immutable content.
/// Serialize each beginFrame to endFrame interval on the cache monitor when sharing across threads.
/// The budget limits resident pages. Evicted pages remain alive until their final GPU fence.
@NotNullByDefault
public final class PagedAtlasCache implements AutoCloseable {
    /// Pixel coordinates in a borrowed atlas page, valid for the recording frame.
    ///
    /// @param texture backing atlas page
    /// @param x horizontal texel offset inside the page
    /// @param y vertical texel offset inside the page
    /// @param width region width in texels
    /// @param height region height in texels
    /// @param premultiplied whether texels are alpha-premultiplied
    /// @param offsetX glyph baseline X bearing offset
    /// @param offsetY glyph baseline Y bearing offset
    /// @param colorSpace source color space for shader decoding
    @NotNullByDefault
    public record Region(GpuTexture texture, int x, int y, int width, int height, boolean premultiplied,
                         int offsetX, int offsetY, ColorSpace colorSpace) {
        /// Images have no baseline offset and default to sRGB.
        public Region(GpuTexture texture, int x, int y, int width, int height, boolean premultiplied) {
            this(texture, x, y, width, height, premultiplied, 0, 0, ColorSpace.SRGB);
        }

        /// Backward-compatible constructor defaulting color space to sRGB.
        public Region(GpuTexture texture, int x, int y, int width, int height, boolean premultiplied,
                      int offsetX, int offsetY) {
            this(texture, x, y, width, height, premultiplied, offsetX, offsetY, ColorSpace.SRGB);
        }
    }

    /// Mutable shelf cursor and page-level LRU stamp.
    @NotNullByDefault
    private static final class Page {
        /// Shared storage.
        final GpuTexture texture;
        /// Completed shelves and current row.
        int x, y, row;
        /// Last CPU access.
        long stamp;
        /// Resident allocation size.
        final long bytes;

        /// Starts with the full page available.
        Page(GpuTexture texture) {
            this.texture = texture;
            bytes = (long) texture.width() * texture.height() * texture.format().bytesPerPixel();
        }

        /// Checks the current and next shelves.
        boolean fits(GpuImageData data) {
            return texture.format() == data.format() && data.width() <= texture.width()
                    && data.height() <= texture.height() - y - (data.width() > texture.width() - x ? row : 0);
        }
    }

    /// One immutable mapping.
    @NotNullByDefault
    private record Entry(Page page, Region region) {}

    /// Device owning the pages.
    final GpuDevice device;
    /// Fence collector shared with the renderer.
    final ResourceLifecycleTracker tracker;
    /// Preferred square page extent.
    private final int pageSize;
    /// Resident byte ceiling.
    private final long budget;
    /// Live lookup index.
    private final Map<Object, Entry> entries = new HashMap<>();
    /// Resident pages.
    private final List<Page> pages = new ArrayList<>();
    /// Pages evicted while they may already be present in the current command stream.
    private final List<GpuTexture> dropped = new ArrayList<>();
    /// Access and submission high-water marks.
    private long stamp, fence, bytes;
    /// Whether eviction must wait for a submission.
    private boolean recording;

    /// Uses 1024-pixel shelves where the device and budget allow.
    public PagedAtlasCache(GpuDevice device, ResourceLifecycleTracker tracker, long maxMemoryBytes) {
        this(device, tracker, Math.min(1024, device.capabilities().maxTextureDimension()), maxMemoryBytes);
    }

    /// Configures explicit square pages. Larger entries use dedicated pages.
    public PagedAtlasCache(GpuDevice device, ResourceLifecycleTracker tracker, int pageSize, long maxMemoryBytes) {
        if (pageSize < 1 || pageSize > device.capabilities().maxTextureDimension() || maxMemoryBytes < 1) {
            throw new IllegalArgumentException("Invalid atlas size");
        }
        this.device = device;
        this.tracker = Objects.requireNonNull(tracker);
        this.pageSize = pageSize;
        budget = maxMemoryBytes;
    }

    /// Current resident bytes, excluding retired allocations awaiting fences.
    public synchronized long residentBytes() {
        return bytes;
    }

    /// Starts a batch of lookups and uploads.
    public synchronized void beginFrame() {
        if (recording) throw new IllegalStateException("Atlas already recording");
        recording = true;
    }

    /// Protects even pages evicted during recording. Use zero for an aborted recording.
    public synchronized void endFrame(long submittedFence) {
        if (!recording || submittedFence < 0) throw new IllegalStateException("Invalid atlas submission");
        recording = false;
        fence = Math.max(fence, submittedFence);
        for (int i = 0; i < dropped.size(); i++) retire(dropped.get(i));
        dropped.clear();
    }

    /// Hits promote the entire page.
    public synchronized @Nullable Region lookup(Object key) {
        @Nullable Entry entry = entries.get(key);
        if (entry == null) return null;
        entry.page.stamp = ++stamp;
        return entry.region;
    }

    /// Uploads once per residency. Supports logical resources, glyphs and image IDs.
    public synchronized Region put(Object key, GpuImageData data) {
        return put(key, data, 0, 0);
    }

    /// Stores the baseline bearings for exactly the lifetime of the page.
    synchronized Region put(Object key, GpuImageData data, int offsetX, int offsetY) {
        if (!(key instanceof ResourceKey || key instanceof GlyphCacheKey || key instanceof ImageResourceId)) {
            throw new IllegalArgumentException("Unknown atlas key");
        }
        @Nullable Region hit = lookup(key);
        if (hit != null) return hit;
        Page page = allocate(data, data.format() == GpuTextureFormat.RGBA16_FLOAT);
        if (data.width() > page.texture.width() - page.x) {
            page.x = 0;
            page.y += page.row;
            page.row = 0;
        }
        page.texture.uploadRegion(page.x, page.y, data.width(), data.height(), data.pixels(), data.strideBytes());
        var region = new Region(page.texture, page.x, page.y, data.width(), data.height(), data.premultiplied(),
                offsetX, offsetY, data.colorSpace());
        page.x += data.width();
        page.row = Math.max(page.row, data.height());
        page.stamp = ++stamp;
        entries.put(key, new Entry(page, region));
        return region;
    }

    /// Uses an exact texture for arbitrary normalized UVs and clamp-to-edge filtering.
    synchronized Region mesh(ImageResourceId key, GpuImageData data) {
        Page page = allocate(data, true);
        page.texture.uploadRegion(0, 0, data.width(), data.height(), data.pixels(), data.strideBytes());
        var region = new Region(page.texture, 0, 0, data.width(), data.height(), data.premultiplied(),
                0, 0, data.colorSpace());
        page.y = data.height();
        page.stamp = ++stamp;
        entries.put(key, new Entry(page, region));
        return region;
    }

    /// Chooses a compatible shelf or evicts whole cold pages.
    private Page allocate(GpuImageData data, boolean exact) {
        if (!exact)
            for (Page page : pages) if (page.fits(data)) return page;
        int limit = device.capabilities().maxTextureDimension();
        int side = Math.min(pageSize, (int) Math.sqrt(budget / data.format().bytesPerPixel()));
        int w = Math.max(side, data.width()), h = Math.max(side, data.height());
        if (exact || (long) w * h > budget / data.format().bytesPerPixel()) {
            w = data.width();
            h = data.height();
        }
        if (w > limit || h > limit || (long) w * h > budget / data.format().bytesPerPixel()) {
            throw new IllegalArgumentException("Image exceeds atlas limits");
        }
        long required = (long) w * h * data.format().bytesPerPixel();
        while (bytes > budget - required) {
            Page cold = pages.getFirst();
            for (Page page : pages) if (page.stamp < cold.stamp) cold = page;
            drop(cold);
        }
        var page = new Page(device.createTexture(new GpuTextureDescriptor(w, h, data.format(),
                GpuTextureUsage.SAMPLED.mask() | GpuTextureUsage.COPY_DST.mask(), "Image atlas")));
        pages.add(page);
        bytes += page.bytes;
        return page;
    }

    /// Removes lookup visibility immediately.
    private void drop(Page page) {
        pages.remove(page);
        entries.values().removeIf(entry -> entry.page == page);
        bytes -= page.bytes;
        if (recording) dropped.add(page.texture);
        else retire(page.texture);
    }

    /// Defers destruction through the primary queue.
    private void retire(GpuTexture texture) {
        tracker.retireOwned(device.primaryQueue(), fence, texture::close);
    }

    /// Removes all cache entries and schedules page reclamation.
    public synchronized void purgeAll() {
        while (!pages.isEmpty()) drop(pages.getLast());
    }

    /// Retires all pages without closing the shared device.
    @Override
    public void close() {
        purgeAll();
        tracker.collectReclaimable();
    }
}
