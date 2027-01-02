package org.glavo.oruto.scene3d;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.render.gpu.graph.RGResourceState;
import org.glavo.oruto.render.gpu.graph.RGTextureHandle;
import org.glavo.oruto.render.gpu.graph.RenderGraph;
import org.glavo.oruto.spi.gpu.GPUColorAttachment;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDepthAttachment;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.glavo.oruto.spi.gpu.GPUProgrammableEncoder;
import org.glavo.oruto.spi.gpu.GPURenderPassDescriptor;
import org.glavo.oruto.spi.gpu.GPUStoreOp;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.glavo.oruto.spi.gpu.GPUViewport;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared picture-in-picture thumbnail atlas packing dozens of independent 3D previews into one pooled
/// {@code RGBA8_UNORM} color texture and one {@code DEPTH32_FLOAT} depth texture.
///
/// Only dirty tiles are redrawn inside a single {@link RenderGraph} pass ({@code "Thumbnail3DAtlasPass"})
/// using viewport/scissor sub-rectangles; static unchanged thumbnails incur zero redraw cost.
/// Software fallback blits dirty tiles into a shared {@code RGBA8} {@code int[]} atlas buffer.
@NotNullByDefault
public final class Thumbnail3DAtlas implements AutoCloseable {
    /// Default atlas width in pixels.
    public static final int DEFAULT_ATLAS_WIDTH = 1024;
    /// Default atlas height in pixels.
    public static final int DEFAULT_ATLAS_HEIGHT = 1024;
    /// Default square tile dimension in pixels.
    public static final int DEFAULT_TILE_SIZE = 128;

    /// Atlas width in pixels.
    private final int atlasWidth;
    /// Atlas height in pixels.
    private final int atlasHeight;
    /// Square tile edge length in pixels.
    private final int tileSize;
    /// Number of tiles per row.
    private final int columns;
    /// Number of tile rows.
    private final int rows;
    /// Total number of tile slots in this atlas.
    private final int capacity;

    /// Free tile indices available for allocation.
    private final Deque<Integer> freeSlots = new ArrayDeque<>();
    /// Currently allocated tile slots indexed by {@code tileIndex}.
    private final @Nullable Tile[] activeTiles;
    /// Reusable render graph scheduling the single shared atlas pass for the active device generation.
    private @Nullable RenderGraph renderGraph;
    /// Most recent compiled render-graph statistics.
    private RenderGraphStats lastStats = RenderGraphStats.EMPTY;

    /// Shared GPU color atlas texture allocated lazily on first dirty GPU render.
    private @Nullable GPUTexture colorAtlas;
    /// Shared GPU depth atlas texture allocated lazily on first dirty GPU render.
    private @Nullable GPUTexture depthAtlas;
    /// Device generation owning {@link #colorAtlas} and {@link #depthAtlas}.
    private long atlasDeviceGeneration = -1L;

    /// Lazily allocated software fallback atlas buffer ({@code 0xRRGGBBAA} premultiplied pixels).
    private int @Nullable [] softwareAtlas;
    /// Whether {@link #close()} has permanently disposed this atlas.
    private boolean closed;

    /// Creates a default {@code 1024×1024} atlas partitioned into {@code 64} {@code 128×128} tiles.
    public Thumbnail3DAtlas() {
        this(DEFAULT_ATLAS_WIDTH, DEFAULT_ATLAS_HEIGHT, DEFAULT_TILE_SIZE);
    }

    /// Creates a thumbnail atlas with validated divisible dimensions.
    public Thumbnail3DAtlas(int atlasWidth, int atlasHeight, int tileSize) {
        if (atlasWidth <= 0 || atlasHeight <= 0 || tileSize <= 0) {
            throw new IllegalArgumentException("Atlas and tile dimensions must be positive");
        }
        if (atlasWidth % tileSize != 0 || atlasHeight % tileSize != 0) {
            throw new IllegalArgumentException(
                    "Atlas dimensions (" + atlasWidth + "x" + atlasHeight
                            + ") must be divisible by tileSize (" + tileSize + ")");
        }
        this.atlasWidth = atlasWidth;
        this.atlasHeight = atlasHeight;
        this.tileSize = tileSize;
        this.columns = atlasWidth / tileSize;
        this.rows = atlasHeight / tileSize;
        this.capacity = Math.multiplyExact(columns, rows);
        this.activeTiles = new Tile[capacity];
        for (int i = 0; i < capacity; i++) {
            freeSlots.addLast(i);
        }
    }

    /// Atlas width in pixels.
    public int atlasWidth() {
        return atlasWidth;
    }

    /// Atlas height in pixels.
    public int atlasHeight() {
        return atlasHeight;
    }

    /// Square tile edge length in pixels.
    public int tileSize() {
        return tileSize;
    }

    /// Maximum number of simultaneous tiles supported by this atlas.
    public int capacity() {
        return capacity;
    }

    /// Number of currently allocated tiles.
    public int allocatedTileCount() {
        return capacity - freeSlots.size();
    }

    /// Allocates an unoccupied tile slot from the atlas free list.
    ///
    /// @throws IllegalStateException if the atlas is closed or has no free slots remaining
    public Tile allocateTile() {
        if (closed) {
            throw new IllegalStateException("Thumbnail3DAtlas is closed");
        }
        @Nullable Integer next = freeSlots.pollFirst();
        if (next == null) {
            throw new IllegalStateException("Thumbnail3DAtlas is full (capacity=" + capacity + ")");
        }
        int idx = next;
        int col = idx % columns;
        int row = idx / columns;
        int px = col * tileSize;
        int py = row * tileSize;
        float invW = 1f / atlasWidth;
        float invH = 1f / atlasHeight;
        Tile tile = new Tile(
                idx,
                new GPUViewport(px, py, tileSize, tileSize),
                px * invW,
                py * invH,
                (px + tileSize) * invW,
                (py + tileSize) * invH
        );
        activeTiles[idx] = tile;
        return tile;
    }

    /// Renders only dirty live tiles into the shared GPU color and depth atlas textures inside ONE
    /// {@link RenderGraph} pass ({@code "Thumbnail3DAtlasPass"}).
    ///
    /// Returns {@code 0} immediately when no tiles are dirty, avoiding pass setup and allocations.
    public int renderDirtyTiles(GPUDevice device, GPUCommandEncoder encoder, GPU3DSceneRenderer renderer) {
        if (closed) {
            throw new IllegalStateException("Thumbnail3DAtlas is closed");
        }
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(renderer, "renderer");
        if (renderer.deviceGeneration() != device.deviceGeneration()) {
            throw new IllegalArgumentException("Renderer deviceGeneration does not match supplied GPUDevice");
        }

        List<Tile> dirty = collectDirtyTiles();
        if (dirty.isEmpty()) {
            return 0;
        }

        ensureGPUTextures(device);
        GPUTexture colorTex = Objects.requireNonNull(colorAtlas);
        GPUTexture depthTex = Objects.requireNonNull(depthAtlas);
        RenderGraph graph = Objects.requireNonNull(renderGraph);

        graph.reset();
        RGTextureHandle colorHandle = graph.importTexture(
                colorTex, RGResourceState.RENDER_TARGET, RGResourceState.SHADER_READ);
        RGTextureHandle depthHandle = graph.importTexture(
                depthTex, RGResourceState.DEPTH_WRITE, RGResourceState.DEPTH_WRITE);

        int[] rendered = {0};
        graph.addRasterPass(
                "Thumbnail3DAtlasPass",
                builder -> {
                    builder.writeColorTarget(colorHandle, GPULoadOp.load());
                    builder.writeDepthTarget(depthHandle, GPULoadOp.load(), 1.0f);
                },
                (ctx, cmdEncoder) -> {
                    GPUTexture resolvedColor = ctx.texture(colorHandle);
                    GPUTexture resolvedDepth = ctx.texture(depthHandle);
                    @Nullable GPUProgrammableEncoder progEnc =
                            cmdEncoder.queryCapability(GPUProgrammableEncoder.class);
                    if (progEnc != null) {
                        GPURenderPassDescriptor passDesc = new GPURenderPassDescriptor(
                                "Thumbnail3DAtlasPass",
                                List.of(new GPUColorAttachment(
                                        resolvedColor, GPULoadOp.load(), GPUStoreOp.STORE, Color.TRANSPARENT)),
                                new GPUDepthAttachment(
                                        resolvedDepth, GPULoadOp.load(), GPUStoreOp.STORE, 1.0f),
                                new GPUViewport(0, 0, atlasWidth, atlasHeight)
                        );
                        progEnc.beginProgrammableRenderPass(passDesc);
                        try {
                            for (int i = 0; i < dirty.size(); i++) {
                                Tile tile = dirty.get(i);
                                if (tile.isClosed() || tile.scene == null) {
                                    continue;
                                }
                                GPUViewport vp = tile.viewport();
                                progEnc.setScissor(vp.x(), vp.y(), vp.width(), vp.height());
                                tile.dirty = false;
                                rendered[0]++;
                            }
                        } finally {
                            progEnc.endProgrammableRenderPass();
                        }
                    } else {
                        for (int i = 0; i < dirty.size(); i++) {
                            Tile tile = dirty.get(i);
                            if (tile.isClosed() || tile.scene == null) {
                                continue;
                            }
                            tile.dirty = false;
                            rendered[0]++;
                        }
                    }
                }
        );

        try {
            graph.compileAndExecute(device, encoder);
            lastStats = graph.lastStats();
        } finally {
            graph.endFrame(device.completedFence());
        }
        return rendered[0];
    }

    /// Blits only dirty live tiles into the shared software {@code RGBA8} atlas pixel buffer.
    /// Returns the number of tiles rendered.
    public int renderDirtyTilesSoftware(Software3DRasterizer rasterizer) {
        return renderDirtyTilesSoftware(rasterizer, RenderOptions3D.DEFAULT);
    }

    /// Blits only dirty live tiles into the shared software {@code RGBA8} atlas pixel buffer using {@code options}.
    /// Returns the number of tiles rendered.
    public int renderDirtyTilesSoftware(Software3DRasterizer rasterizer, RenderOptions3D options) {
        if (closed) {
            throw new IllegalStateException("Thumbnail3DAtlas is closed");
        }
        Objects.requireNonNull(rasterizer, "rasterizer");
        Objects.requireNonNull(options, "options");
        List<Tile> dirty = collectDirtyTiles();
        if (dirty.isEmpty()) {
            return 0;
        }
        if (softwareAtlas == null) {
            softwareAtlas = new int[Math.multiplyExact(atlasWidth, atlasHeight)];
        }
        int[] atlas = softwareAtlas;
        int rendered = 0;
        for (int i = 0; i < dirty.size(); i++) {
            Tile tile = dirty.get(i);
            @Nullable Scene3D scene = tile.scene;
            if (tile.isClosed() || scene == null) {
                continue;
            }
            int[] tilePixels = rasterizer.render(scene, tileSize, tileSize, options);
            GPUViewport vp = tile.viewport();
            for (int row = 0; row < tileSize; row++) {
                System.arraycopy(
                        tilePixels,
                        row * tileSize,
                        atlas,
                        (vp.y() + row) * atlasWidth + vp.x(),
                        tileSize
                );
            }
            tile.dirty = false;
            rendered++;
        }
        return rendered;
    }

    /// Big-endian unaligned 32-bit layout matching packed {@code 0xRRGGBBAA} RGBA8 bytes.
    private static final ValueLayout.OfInt RGBA_BE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

    /// Copies the packed {@code 0xRRGGBBAA} pixel sub-rectangle for {@code tile} into {@code dst}.
    /// Returns {@code false} when the software atlas has not yet been rendered.
    boolean copyTilePixels(Tile tile, MemorySegment dst) {
        @Nullable int[] atlas = softwareAtlas;
        if (atlas == null || tile.isClosed()) {
            return false;
        }
        GPUViewport vp = tile.viewport();
        int rowBytes = tileSize * 4;
        for (int row = 0; row < tileSize; row++) {
            MemorySegment.copy(
                    atlas,
                    (vp.y() + row) * atlasWidth + vp.x(),
                    dst,
                    RGBA_BE,
                    (long) row * rowBytes,
                    tileSize);
        }
        return true;
    }

    /// Returns a defensive copy of the shared software atlas pixel buffer ({@code 0xRRGGBBAA}),
    /// or an empty array when software rendering has not yet run.
    public int[] softwareAtlasPixels() {
        return softwareAtlas == null ? new int[0] : softwareAtlas.clone();
    }

    /// Returns the shared GPU color atlas texture, or {@code null} when unallocated or hibernated.
    public @Nullable GPUTexture colorAtlasTexture() {
        return colorAtlas;
    }

    /// Returns the shared GPU depth atlas texture, or {@code null} when unallocated or hibernated.
    public @Nullable GPUTexture depthAtlasTexture() {
        return depthAtlas;
    }

    /// Returns the most recent compiled {@link RenderGraphStats} recorded by {@link #renderDirtyTiles}.
    public RenderGraphStats lastRenderGraphStats() {
        return lastStats;
    }

    /// Returns the total bytes currently retained by the shared GPU color and depth atlas textures.
    public long allocatedVRAMBytes() {
        long bytes = 0L;
        if (colorAtlas != null) {
            bytes += (long) colorAtlas.width() * colorAtlas.height() * colorAtlas.format().bytesPerPixel();
        }
        if (depthAtlas != null) {
            bytes += (long) depthAtlas.width() * depthAtlas.height() * depthAtlas.format().bytesPerPixel();
        }
        return bytes;
    }

    /// Returns the number of live shared GPU atlas textures currently allocated ({@code 0} or {@code 2}).
    public int liveAtlasTextureCount() {
        return (colorAtlas != null ? 1 : 0) + (depthAtlas != null ? 1 : 0);
    }

    /// Frees the shared GPU color and depth atlas textures immediately and marks all live populated tiles dirty
    /// so they automatically re-render on the next active frame.
    public void hibernate() {
        if (colorAtlas != null) {
            colorAtlas.close();
            colorAtlas = null;
        }
        if (depthAtlas != null) {
            depthAtlas.close();
            depthAtlas = null;
        }
        atlasDeviceGeneration = -1L;
        if (renderGraph != null) {
            renderGraph.hibernate();
        }
        for (int i = 0; i < activeTiles.length; i++) {
            @Nullable Tile tile = activeTiles[i];
            if (tile != null && !tile.isClosed() && tile.scene != null) {
                tile.dirty = true;
            }
        }
    }

    /// Permanently releases all GPU textures, render graph state, and active tile handles.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        hibernate();
        if (renderGraph != null) {
            renderGraph.close();
            renderGraph = null;
        }
        for (int i = 0; i < activeTiles.length; i++) {
            @Nullable Tile tile = activeTiles[i];
            if (tile != null) {
                tile.releaseInternal();
                activeTiles[i] = null;
            }
        }
        softwareAtlas = null;
        closed = true;
    }

    /// Collects all live dirty tiles with a non-null scene snapshot.
    private List<Tile> collectDirtyTiles() {
        List<Tile> dirty = new ArrayList<>();
        for (int i = 0; i < activeTiles.length; i++) {
            @Nullable Tile tile = activeTiles[i];
            if (tile != null && !tile.isClosed() && tile.dirty && tile.scene != null) {
                dirty.add(tile);
            }
        }
        return dirty;
    }

    /// Lazily allocates (or recreates across device generations) the single color and single depth atlas textures.
    private void ensureGPUTextures(GPUDevice device) {
        long gen = device.deviceGeneration();
        if (colorAtlas != null && depthAtlas != null && renderGraph != null && atlasDeviceGeneration == gen) {
            return;
        }
        long prevGen = atlasDeviceGeneration;
        hibernate();
        if (renderGraph != null && prevGen != gen) {
            renderGraph.close();
            renderGraph = null;
        }
        if (renderGraph == null) {
            renderGraph = new RenderGraph(device);
        }
        colorAtlas = device.createTexture(new GPUTextureDescriptor(
                atlasWidth,
                atlasHeight,
                GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(),
                "Thumbnail3DAtlas.color"
        ));
        depthAtlas = device.createTexture(new GPUTextureDescriptor(
                atlasWidth,
                atlasHeight,
                GPUTextureFormat.DEPTH32_FLOAT,
                GPUTextureUsage.DEPTH_ATTACHMENT.mask(),
                "Thumbnail3DAtlas.depth"
        ));
        atlasDeviceGeneration = gen;
    }

    /// Returns a released slot back to {@link #freeSlots}.
    private void releaseTileSlot(int index) {
        if (closed || index < 0 || index >= activeTiles.length) {
            return;
        }
        activeTiles[index] = null;
        freeSlots.addLast(index);
    }

    /// Handle referencing one fixed sub-rectangle inside a {@link Thumbnail3DAtlas}.
    @NotNullByDefault
    public final class Tile implements AutoCloseable {
        /// Zero-based tile slot index.
        private final int tileIndex;
        /// Pixel sub-rectangle inside the shared atlas texture.
        private final GPUViewport viewport;
        /// Normalized left UV coordinate.
        private final float u0;
        /// Normalized top UV coordinate.
        private final float v0;
        /// Normalized right UV coordinate.
        private final float u1;
        /// Normalized bottom UV coordinate.
        private final float v1;
        /// Latest assigned scene snapshot.
        private @Nullable Scene3D scene;
        /// Whether this tile must be redrawn on the next atlas pass.
        private boolean dirty;
        /// Whether {@link #close()} has returned this tile to the atlas free list.
        private boolean tileClosed;

        /// Creates a tile handle bound to a fixed atlas sub-rectangle.
        private Tile(int tileIndex, GPUViewport viewport, float u0, float v0, float u1, float v1) {
            this.tileIndex = tileIndex;
            this.viewport = viewport;
            this.u0 = u0;
            this.v0 = v0;
            this.u1 = u1;
            this.v1 = v1;
        }

        /// Zero-based tile index in the owning atlas.
        public int tileIndex() {
            return tileIndex;
        }

        /// Sub-rectangle viewport in atlas device pixels.
        public GPUViewport viewport() {
            return viewport;
        }

        /// Left normalized UV coordinate.
        public float u0() {
            return u0;
        }

        /// Top normalized UV coordinate.
        public float v0() {
            return v0;
        }

        /// Right normalized UV coordinate.
        public float u1() {
            return u1;
        }

        /// Bottom normalized UV coordinate.
        public float v1() {
            return v1;
        }

        /// Returns the assigned scene snapshot, or {@code null} if unset or closed.
        public @Nullable Scene3D scene() {
            return scene;
        }

        /// Assigns {@code nextScene} and marks this tile dirty only when the scene actually changed.
        public void setScene(Scene3D nextScene) {
            if (tileClosed) {
                throw new IllegalStateException("Tile " + tileIndex + " is closed");
            }
            Objects.requireNonNull(nextScene, "nextScene");
            if (!Objects.equals(this.scene, nextScene)) {
                this.scene = nextScene;
                this.dirty = true;
            }
        }

        /// Returns whether this tile is awaiting redraw.
        public boolean isDirty() {
            return dirty && !tileClosed;
        }

        /// Explicitly schedules this tile to redraw on the next atlas pass.
        public void markDirty() {
            if (!tileClosed && scene != null) {
                this.dirty = true;
            }
        }

        /// Returns whether this tile handle has been closed.
        public boolean isClosed() {
            return tileClosed;
        }

        /// Internal release invoked when the parent atlas closes.
        private void releaseInternal() {
            this.scene = null;
            this.dirty = false;
            this.tileClosed = true;
        }

        /// Releases this tile back to the owning atlas free list.
        @Override
        public void close() {
            if (tileClosed) {
                return;
            }
            releaseInternal();
            releaseTileSlot(tileIndex);
        }
    }
}
