package org.glavo.oruto.render.gpu.graph;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.gpu.GPUBarrierScope;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPULoadAction;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.glavo.oruto.spi.gpu.GPUProgrammableEncoder;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.RenderGraphStats;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable, zero-steady-state-allocation declarative render graph.
/// Compiles passes with dead-pass culling, interval-based transient resource aliasing,
/// and automatic GPU resource barrier insertion.
@NotNullByDefault
public final class RenderGraph implements RenderGraphBuilder, AutoCloseable {
    /// Cached barrier enum values indexed by ordinal to avoid per-frame array clones.
    private static final GPUBarrierScope[] BARRIER_SCOPES = GPUBarrierScope.values();

    /// Pooled metadata record for one declared pass.
    @NotNullByDefault
    private static final class PassNode {
        /// Human-readable pass label.
        String name = "";
        /// True for compute passes; false for raster passes.
        boolean compute;
        /// Explicit side-effect flag protecting the pass from dead-pass culling.
        boolean sideEffect;
        /// True after dead-pass culling if this pass contributes to a live output.
        boolean live;
        /// Recording callback executed when this pass survives culling.
        @Nullable BiConsumer<RGPassContext, GPUCommandEncoder> execute;
        /// Start offset in graph-wide flat access arrays.
        int accessStart;
        /// Number of access entries belonging to this pass.
        int accessCount;
        /// Producer pass indices feeding this pass (deduplicated).
        int[] depIndices = new int[8];
        /// Number of active entries in {@link #depIndices}.
        int depCount;

        /// Adds a producer dependency if not already recorded.
        void addDependency(int producerPass) {
            for (int i = 0; i < depCount; i++) {
                if (depIndices[i] == producerPass) {
                    return;
                }
            }
            if (depCount == depIndices.length) {
                depIndices = Arrays.copyOf(depIndices, depIndices.length * 2);
            }
            depIndices[depCount++] = producerPass;
        }

        /// Clears frame references without releasing internal arrays.
        void reset() {
            name = "";
            compute = false;
            sideEffect = false;
            live = false;
            execute = null;
            accessStart = 0;
            accessCount = 0;
            depCount = 0;
        }
    }

    /// Reusable fluent pass builder avoiding per-pass wrapper allocations.
    @NotNullByDefault
    private final class PassBuilderImpl implements RGPassBuilder {
        /// Index of the pass currently being declared.
        int passIndex;

        @Override
        public RGPassBuilder readTexture(RGTextureHandle handle) {
            int idx = validateTexture(handle);
            recordAccess(idx, false, false, false, RGResourceState.SHADER_READ);
            return this;
        }

        @Override
        public RGPassBuilder writeColorTarget(RGTextureHandle handle, GPULoadOp loadOp) {
            Objects.requireNonNull(loadOp, "loadOp");
            int idx = validateTexture(handle);
            boolean preservesPrior = loadOp.action() == GPULoadAction.LOAD;
            recordAccess(idx, false, true, preservesPrior, RGResourceState.RENDER_TARGET);
            return this;
        }

        @Override
        public RGPassBuilder writeColorTarget(RGTextureHandle handle, GPULoadOp loadOp, Color clearColor) {
            Objects.requireNonNull(loadOp, "loadOp");
            Objects.requireNonNull(clearColor, "clearColor");
            return writeColorTarget(handle, loadOp);
        }

        @Override
        public RGPassBuilder writeDepthTarget(RGTextureHandle handle, GPULoadOp loadOp, float clearDepth) {
            Objects.requireNonNull(loadOp, "loadOp");
            int idx = validateTexture(handle);
            boolean preservesPrior = loadOp.action() == GPULoadAction.LOAD;
            recordAccess(idx, false, true, preservesPrior, RGResourceState.DEPTH_WRITE);
            return this;
        }

        @Override
        public RGPassBuilder readBuffer(RGBufferHandle handle) {
            int idx = validateBuffer(handle);
            recordAccess(idx, true, false, false, RGResourceState.SHADER_READ);
            return this;
        }

        @Override
        public RGPassBuilder writeStorageBuffer(RGBufferHandle handle) {
            int idx = validateBuffer(handle);
            recordAccess(idx, true, true, false, RGResourceState.COMPUTE_WRITE);
            return this;
        }

        @Override
        public RGPassBuilder writeStorageTexture(RGTextureHandle handle) {
            int idx = validateTexture(handle);
            recordAccess(idx, false, true, false, RGResourceState.COMPUTE_WRITE);
            return this;
        }

        @Override
        public RGPassBuilder setSideEffect(boolean sideEffect) {
            passes[passIndex].sideEffect = sideEffect;
            return this;
        }
    }

    /// Reusable execution context avoiding per-pass wrapper allocations.
    @NotNullByDefault
    private final class PassContextImpl implements RGPassContext {
        /// Active device for the current execution.
        @Nullable GPUDevice activeDevice;

        @Override
        public GPUTexture texture(RGTextureHandle handle) {
            int idx = validateTexture(handle);
            @Nullable GPUTexture physical = texPhysical[idx];
            if (physical == null) {
                throw new IllegalStateException("Texture handle " + idx + " has no physical allocation in this pass");
            }
            return physical;
        }

        @Override
        public GPUBuffer buffer(RGBufferHandle handle) {
            int idx = validateBuffer(handle);
            @Nullable GPUBuffer physical = bufPhysical[idx];
            if (physical == null) {
                throw new IllegalStateException("Buffer handle " + idx + " has no physical allocation in this pass");
            }
            return physical;
        }

        @Override
        public GPUDevice device() {
            @Nullable GPUDevice device = activeDevice;
            if (device == null) {
                throw new IllegalStateException("RGPassContext used outside pass execution");
            }
            return device;
        }
    }

    /// Transient physical resource pool backing this graph.
    private final RGTransientPool transientPool;
    /// True when this graph created and owns {@link #transientPool}.
    private final boolean ownsPool;
    /// Reusable pass builder callback target.
    private final PassBuilderImpl passBuilder = new PassBuilderImpl();
    /// Reusable pass execution context.
    private final PassContextImpl passContext = new PassContextImpl();

    // --- Texture descriptor and state arrays ---
    /// Whether each texture handle refers to an externally imported texture.
    private boolean[] texImported = new boolean[16];
    /// Borrowed external texture references for imported handles.
    private @Nullable GPUTexture[] texExternal = new GPUTexture[16];
    /// Resolved physical texture for each handle during execution.
    private @Nullable GPUTexture[] texPhysical = new GPUTexture[16];
    /// Requested texture width in pixels.
    private int[] texWidth = new int[16];
    /// Requested texture height in pixels.
    private int[] texHeight = new int[16];
    /// Requested texture usage bitmask.
    private int[] texUsageMask = new int[16];
    /// Requested texture format.
    private @Nullable GPUTextureFormat[] texFormat = new GPUTextureFormat[16];
    /// Requested texture debug label.
    private @Nullable String[] texLabel = new String[16];
    /// Estimated texture size in bytes.
    private long[] texByteSize = new long[16];
    /// Initial state before pass 0.
    private @Nullable RGResourceState[] texInitialState = new RGResourceState[16];
    /// Expected final state after the last pass.
    private @Nullable RGResourceState[] texFinalState = new RGResourceState[16];
    /// Current tracked state during barrier insertion.
    private @Nullable RGResourceState[] texCurrentState = new RGResourceState[16];
    /// First live pass index referencing each transient texture.
    private int[] texFirstLivePass = new int[16];
    /// Last live pass index referencing each transient texture.
    private int[] texLastLivePass = new int[16];
    /// Index of the most recent pass writing each texture during graph build.
    private int[] texLastWriterPass = new int[16];
    /// Cached reusable handle objects indexed by slot.
    private @Nullable RGTextureHandle[] texHandles = new RGTextureHandle[16];
    /// Number of declared texture handles in the current build.
    private int texCount;

    // --- Buffer descriptor and state arrays ---
    /// Whether each buffer handle refers to an externally imported buffer.
    private boolean[] bufImported = new boolean[16];
    /// Borrowed external buffer references for imported handles.
    private @Nullable GPUBuffer[] bufExternal = new GPUBuffer[16];
    /// Resolved physical buffer for each handle during execution.
    private @Nullable GPUBuffer[] bufPhysical = new GPUBuffer[16];
    /// Requested buffer size in bytes.
    private long[] bufByteSize = new long[16];
    /// Requested buffer usage bitmask.
    private int[] bufUsageMask = new int[16];
    /// Whether host writes are permitted.
    private boolean[] bufHostWritable = new boolean[16];
    /// Requested buffer debug label.
    private @Nullable String[] bufLabel = new String[16];
    /// Initial state before pass 0.
    private @Nullable RGResourceState[] bufInitialState = new RGResourceState[16];
    /// Expected final state after the last pass.
    private @Nullable RGResourceState[] bufFinalState = new RGResourceState[16];
    /// Current tracked state during barrier insertion.
    private @Nullable RGResourceState[] bufCurrentState = new RGResourceState[16];
    /// First live pass index referencing each transient buffer.
    private int[] bufFirstLivePass = new int[16];
    /// Last live pass index referencing each transient buffer.
    private int[] bufLastLivePass = new int[16];
    /// Index of the most recent pass writing each buffer during graph build.
    private int[] bufLastWriterPass = new int[16];
    /// Cached reusable handle objects indexed by slot.
    private @Nullable RGBufferHandle[] bufHandles = new RGBufferHandle[16];
    /// Number of declared buffer handles in the current build.
    private int bufCount;

    // --- Flat per-pass access records ---
    /// Resource index into texture or buffer arrays.
    private int[] accessResource = new int[64];
    /// True if the access refers to a buffer handle; false for a texture handle.
    private boolean[] accessIsBuffer = new boolean[64];
    /// True for write accesses; false for read accesses.
    private boolean[] accessIsWrite = new boolean[64];
    /// True if a write preserves prior contents (for example {@link GPULoadAction#LOAD}).
    private boolean[] accessPreservesPrior = new boolean[64];
    /// Required resource state for this access.
    private @Nullable RGResourceState[] accessState = new RGResourceState[64];
    /// Total number of declared resource accesses in the current build.
    private int accessCount;

    // --- Pass node pool and DFS stack ---
    /// Pooled pass nodes reused across frames.
    private @Nullable PassNode[] passes = new PassNode[16];
    /// Number of declared passes in the current build.
    private int passCount;
    /// Reusable primitive stack for backward dead-pass culling.
    private int[] workStack = new int[16];

    // --- Direct pool stats folded from external leases (e.g., OffscreenLayerPool) ---
    /// Direct texture lease requests recorded for the current frame.
    private int pendingDirectTexRequested;
    /// Direct distinct physical textures used in the current frame.
    private int pendingDirectTexPhysical;
    /// Direct VRAM bytes saved in the current frame.
    private long pendingDirectVramSaved;

    // --- Latest compiled stats stored as primitives for zero-alloc steady state ---
    /// Total declared passes in the most recent compile.
    private int lastTotalPasses;
    /// Number of culled passes in the most recent compile.
    private int lastCulledPasses;
    /// Transient textures requested by live passes (including folded direct leases).
    private int lastTransientTexRequested;
    /// Distinct physical textures allocated for live passes (including folded direct leases).
    private int lastPhysicalTexAllocated;
    /// VRAM bytes saved via aliasing/pooling (including folded direct leases).
    private long lastVramSavedBytes;
    /// Live pass names retained for lazy snapshot construction and equality checks.
    private @Nullable String[] lastPassNames = new String[16];
    /// Count of valid entries in {@link #lastPassNames}.
    private int lastPassNamesCount;
    /// Edge producer pass names retained across {@link #reset()} for lazy snapshot construction.
    private @Nullable String[] lastEdgeFromName = new String[32];
    /// Edge consumer pass names retained across {@link #reset()} for lazy snapshot construction.
    private @Nullable String[] lastEdgeToName = new String[32];
    /// Edge producer pass indices for lazy snapshot construction.
    private int[] lastEdgeFrom = new int[32];
    /// Edge consumer pass indices for lazy snapshot construction.
    private int[] lastEdgeTo = new int[32];
    /// Edge resource indices for lazy snapshot construction.
    private int[] lastEdgeRes = new int[32];
    /// Edge resource kind flags (true = buffer, false = texture).
    private boolean[] lastEdgeIsBuffer = new boolean[32];
    /// Count of valid entries in edge arrays.
    private int lastEdgeCount;
    /// Lazily materialized immutable snapshot reused while topology remains unchanged.
    private @Nullable RenderGraphStats cachedStats = RenderGraphStats.EMPTY;

    /// Creates a render graph owning a fresh {@link RGTransientPool} with no fence tracker.
    public RenderGraph(GPUDevice device) {
        this(new RGTransientPool(device), true);
    }

    /// Creates a render graph owning a fresh {@link RGTransientPool} backed by {@code tracker}.
    public RenderGraph(GPUDevice device, @Nullable ResourceLifecycleTracker tracker) {
        this(new RGTransientPool(device, tracker), true);
    }

    /// Creates a render graph borrowing an externally managed {@link RGTransientPool}.
    public RenderGraph(RGTransientPool transientPool) {
        this(Objects.requireNonNull(transientPool, "transientPool"), false);
    }

    /// Initializes the graph with the specified transient pool and ownership flag.
    private RenderGraph(RGTransientPool transientPool, boolean ownsPool) {
        this.transientPool = transientPool;
        this.ownsPool = ownsPool;
    }

    /// Returns the underlying transient physical resource pool.
    public RGTransientPool transientPool() {
        return transientPool;
    }

    /// Records direct pool lease metrics (for example from {@code OffscreenLayerPool}) to include
    /// in the next {@link #compileAndExecute} statistics snapshot.
    public void recordDirectPoolStats(int requested, int physical, long savedBytes) {
        pendingDirectTexRequested = Math.max(0, requested);
        pendingDirectTexPhysical = Math.min(pendingDirectTexRequested, Math.max(0, physical));
        pendingDirectVramSaved = Math.max(0L, savedBytes);
    }

    /// Resets per-frame cursors and clears borrowed external references without freeing internal arrays.
    public void reset() {
        for (int i = 0; i < texCount; i++) {
            texExternal[i] = null;
            texPhysical[i] = null;
            texLabel[i] = null;
            texFormat[i] = null;
            texInitialState[i] = null;
            texFinalState[i] = null;
            texCurrentState[i] = null;
        }
        for (int i = 0; i < bufCount; i++) {
            bufExternal[i] = null;
            bufPhysical[i] = null;
            bufLabel[i] = null;
            bufInitialState[i] = null;
            bufFinalState[i] = null;
            bufCurrentState[i] = null;
        }
        for (int i = 0; i < accessCount; i++) {
            accessState[i] = null;
        }
        for (int i = 0; i < passCount; i++) {
            passes[i].reset();
        }
        texCount = 0;
        bufCount = 0;
        accessCount = 0;
        passCount = 0;
        pendingDirectTexRequested = 0;
        pendingDirectTexPhysical = 0;
        pendingDirectVramSaved = 0L;
    }

    @Override
    public RGTextureHandle createTransientTexture(RGTextureDesc desc) {
        Objects.requireNonNull(desc, "desc");
        int idx = allocateTextureSlot();
        texImported[idx] = false;
        texExternal[idx] = null;
        texPhysical[idx] = null;
        texWidth[idx] = desc.width();
        texHeight[idx] = desc.height();
        texFormat[idx] = desc.format();
        texUsageMask[idx] = desc.usageMask();
        texLabel[idx] = desc.label();
        texByteSize[idx] = desc.estimatedByteSize();
        texInitialState[idx] = RGResourceState.UNDEFINED;
        texFinalState[idx] = RGResourceState.UNDEFINED;
        texCurrentState[idx] = RGResourceState.UNDEFINED;
        texFirstLivePass[idx] = -1;
        texLastLivePass[idx] = -1;
        texLastWriterPass[idx] = -1;
        return texHandles[idx];
    }

    @Override
    public RGTextureHandle importTexture(GPUTexture external, RGResourceState initialState,
                                         RGResourceState finalState) {
        Objects.requireNonNull(external, "external");
        Objects.requireNonNull(initialState, "initialState");
        Objects.requireNonNull(finalState, "finalState");
        int idx = allocateTextureSlot();
        texImported[idx] = true;
        texExternal[idx] = external;
        texPhysical[idx] = external;
        texWidth[idx] = external.width();
        texHeight[idx] = external.height();
        texFormat[idx] = external.format();
        texUsageMask[idx] = external.usageMask();
        texLabel[idx] = "Imported";
        texByteSize[idx] = (long) external.width() * external.height() * external.format().bytesPerPixel();
        texInitialState[idx] = initialState;
        texFinalState[idx] = finalState;
        texCurrentState[idx] = initialState;
        texFirstLivePass[idx] = -1;
        texLastLivePass[idx] = -1;
        texLastWriterPass[idx] = -1;
        return texHandles[idx];
    }

    @Override
    public RGBufferHandle createTransientBuffer(RGBufferDesc desc) {
        Objects.requireNonNull(desc, "desc");
        int idx = allocateBufferSlot();
        bufImported[idx] = false;
        bufExternal[idx] = null;
        bufPhysical[idx] = null;
        bufByteSize[idx] = desc.byteSize();
        bufUsageMask[idx] = desc.usageMask();
        bufHostWritable[idx] = desc.hostWritable();
        bufLabel[idx] = desc.label();
        bufInitialState[idx] = RGResourceState.UNDEFINED;
        bufFinalState[idx] = RGResourceState.UNDEFINED;
        bufCurrentState[idx] = RGResourceState.UNDEFINED;
        bufFirstLivePass[idx] = -1;
        bufLastLivePass[idx] = -1;
        bufLastWriterPass[idx] = -1;
        return bufHandles[idx];
    }

    @Override
    public RGBufferHandle importBuffer(GPUBuffer external, RGResourceState initialState,
                                       RGResourceState finalState) {
        Objects.requireNonNull(external, "external");
        Objects.requireNonNull(initialState, "initialState");
        Objects.requireNonNull(finalState, "finalState");
        int idx = allocateBufferSlot();
        bufImported[idx] = true;
        bufExternal[idx] = external;
        bufPhysical[idx] = external;
        bufByteSize[idx] = external.byteSize();
        bufUsageMask[idx] = external.usageMask();
        bufHostWritable[idx] = false;
        bufLabel[idx] = "ImportedBuffer";
        bufInitialState[idx] = initialState;
        bufFinalState[idx] = finalState;
        bufCurrentState[idx] = initialState;
        bufFirstLivePass[idx] = -1;
        bufLastLivePass[idx] = -1;
        bufLastWriterPass[idx] = -1;
        return bufHandles[idx];
    }

    @Override
    public void addRasterPass(
            String name,
            Consumer<RGPassBuilder> setup,
            BiConsumer<RGPassContext, GPUCommandEncoder> execute
    ) {
        addPass(name, false, setup, execute);
    }

    @Override
    public void addComputePass(
            String name,
            Consumer<RGPassBuilder> setup,
            BiConsumer<RGPassContext, GPUCommandEncoder> execute
    ) {
        addPass(name, true, setup, execute);
    }

    /// Declares a raster or compute pass, invokes its setup callback, and links producer-consumer edges.
    private void addPass(
            String name,
            boolean compute,
            Consumer<RGPassBuilder> setup,
            BiConsumer<RGPassContext, GPUCommandEncoder> execute
    ) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(setup, "setup");
        Objects.requireNonNull(execute, "execute");
        if (passCount == passes.length) {
            passes = Arrays.copyOf(passes, passCount * 2);
        }
        if (passes[passCount] == null) {
            passes[passCount] = new PassNode();
        }
        int pIdx = passCount++;
        PassNode node = passes[pIdx];
        node.reset();
        node.name = name;
        node.compute = compute;
        node.execute = execute;
        node.accessStart = accessCount;

        passBuilder.passIndex = pIdx;
        setup.accept(passBuilder);
        node.accessCount = accessCount - node.accessStart;

        // First pass: link reads and content-preserving writes to previous writers.
        int end = node.accessStart + node.accessCount;
        for (int a = node.accessStart; a < end; a++) {
            int res = accessResource[a];
            if (!accessIsWrite[a] || accessPreservesPrior[a]) {
                int writer = accessIsBuffer[a] ? bufLastWriterPass[res] : texLastWriterPass[res];
                if (writer >= 0 && writer != pIdx) {
                    node.addDependency(writer);
                }
            }
        }
        // Second pass: record this pass as the latest writer so same-pass read+write never self-loops.
        for (int a = node.accessStart; a < end; a++) {
            if (accessIsWrite[a]) {
                int res = accessResource[a];
                if (accessIsBuffer[a]) {
                    bufLastWriterPass[res] = pIdx;
                } else {
                    texLastWriterPass[res] = pIdx;
                }
            }
        }
    }

    /// Compiles the declared graph (dead-pass culling, transient aliasing, automatic barriers)
    /// and executes all surviving passes into {@code encoder}.
    public void compileAndExecute(GPUDevice device, GPUCommandEncoder encoder) {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(encoder, "encoder");

        // 1. Dead-pass culling from side-effect and external-output root passes.
        if (workStack.length < passCount) {
            workStack = new int[Math.max(workStack.length * 2, passCount)];
        }
        int stackTop = 0;
        for (int p = 0; p < passCount; p++) {
            PassNode node = passes[p];
            node.live = false;
            boolean isRoot = node.sideEffect;
            if (!isRoot) {
                int end = node.accessStart + node.accessCount;
                for (int a = node.accessStart; a < end; a++) {
                    if (accessIsWrite[a]) {
                        int res = accessResource[a];
                        if (accessIsBuffer[a] ? bufImported[res] : texImported[res]) {
                            isRoot = true;
                            break;
                        }
                    }
                }
            }
            if (isRoot) {
                node.live = true;
                workStack[stackTop++] = p;
            }
        }
        while (stackTop > 0) {
            int curr = workStack[--stackTop];
            PassNode node = passes[curr];
            for (int i = 0; i < node.depCount; i++) {
                int producer = node.depIndices[i];
                PassNode prodNode = passes[producer];
                if (!prodNode.live) {
                    prodNode.live = true;
                    workStack[stackTop++] = producer;
                }
            }
        }

        int livePassCount = 0;
        for (int p = 0; p < passCount; p++) {
            if (passes[p].live) {
                livePassCount++;
            }
        }
        int culledPasses = passCount - livePassCount;

        // 2. Transient liveness interval computation across live passes only.
        for (int t = 0; t < texCount; t++) {
            texFirstLivePass[t] = -1;
            texLastLivePass[t] = -1;
            texPhysical[t] = texImported[t] ? texExternal[t] : null;
            texCurrentState[t] = texInitialState[t];
        }
        for (int b = 0; b < bufCount; b++) {
            bufFirstLivePass[b] = -1;
            bufLastLivePass[b] = -1;
            bufPhysical[b] = bufImported[b] ? bufExternal[b] : null;
            bufCurrentState[b] = bufInitialState[b];
        }
        for (int p = 0; p < passCount; p++) {
            PassNode node = passes[p];
            if (!node.live) {
                continue;
            }
            int end = node.accessStart + node.accessCount;
            for (int a = node.accessStart; a < end; a++) {
                int res = accessResource[a];
                if (accessIsBuffer[a]) {
                    if (!bufImported[res]) {
                        if (bufFirstLivePass[res] == -1) {
                            bufFirstLivePass[res] = p;
                        }
                        bufLastLivePass[res] = p;
                    }
                } else {
                    if (!texImported[res]) {
                        if (texFirstLivePass[res] == -1) {
                            texFirstLivePass[res] = p;
                        }
                        texLastLivePass[res] = p;
                    }
                }
            }
        }

        // Assign physical pooled resources greedily in ascending firstLivePass order.
        transientPool.beginGraphCompilation();
        int transientTexRequested = 0;
        long transientTexRequestedBytes = 0L;
        for (int p = 0; p < passCount; p++) {
            PassNode node = passes[p];
            if (!node.live) {
                continue;
            }
            int end = node.accessStart + node.accessCount;
            for (int a = node.accessStart; a < end; a++) {
                int res = accessResource[a];
                if (accessIsBuffer[a]) {
                    if (!bufImported[res] && bufFirstLivePass[res] == p && bufPhysical[res] == null) {
                        bufPhysical[res] = transientPool.acquireAliasedBuffer(
                                bufByteSize[res],
                                bufUsageMask[res],
                                bufHostWritable[res],
                                bufLabel[res],
                                bufFirstLivePass[res],
                                bufLastLivePass[res]
                        );
                    }
                } else {
                    if (!texImported[res] && texFirstLivePass[res] == p && texPhysical[res] == null) {
                        transientTexRequested++;
                        transientTexRequestedBytes += texByteSize[res];
                        texPhysical[res] = transientPool.acquireAliasedTexture(
                                texWidth[res],
                                texHeight[res],
                                texFormat[res],
                                texUsageMask[res],
                                texLabel[res],
                                texFirstLivePass[res],
                                texLastLivePass[res]
                        );
                    }
                }
            }
        }
        int physicalTexAllocated = transientPool.graphPhysicalTextureCount();
        long physicalTexAllocatedBytes = transientPool.graphPhysicalTextureBytes();
        long vramSavedBytes = Math.max(0L, transientTexRequestedBytes - physicalTexAllocatedBytes);

        // Update primitive stats and invalidate cached snapshot only if topology or counts changed.
        updateStatsCache(
                passCount,
                culledPasses,
                transientTexRequested + pendingDirectTexRequested,
                physicalTexAllocated + pendingDirectTexPhysical,
                vramSavedBytes + pendingDirectVramSaved
        );

        // 3. Automatic barrier insertion & 4. Live pass execution in topological declaration order.
        passContext.activeDevice = device;
        try {
            @Nullable GPUProgrammableEncoder programmable =
                    encoder.queryCapability(GPUProgrammableEncoder.class);
            for (int p = 0; p < passCount; p++) {
                PassNode node = passes[p];
                if (!node.live) {
                    continue;
                }
                int end = node.accessStart + node.accessCount;
                int barrierMask = 0;
                for (int a = node.accessStart; a < end; a++) {
                    int res = accessResource[a];
                    RGResourceState prev = accessIsBuffer[a] ? bufCurrentState[res] : texCurrentState[res];
                    RGResourceState next = accessState[a];
                    @Nullable GPUBarrierScope scope = deriveBarrierScope(prev, next, node.compute);
                    if (scope != null) {
                        barrierMask |= 1 << scope.ordinal();
                    }
                }
                if (programmable != null && barrierMask != 0) {
                    for (int s = 0; s < BARRIER_SCOPES.length; s++) {
                        if ((barrierMask & (1 << s)) != 0) {
                            programmable.memoryBarrier(BARRIER_SCOPES[s]);
                        }
                    }
                }
                // Apply read state updates before write state updates so writes win on read+write resources.
                for (int a = node.accessStart; a < end; a++) {
                    if (!accessIsWrite[a]) {
                        int res = accessResource[a];
                        if (accessIsBuffer[a]) {
                            bufCurrentState[res] = accessState[a];
                        } else {
                            texCurrentState[res] = accessState[a];
                        }
                    }
                }
                for (int a = node.accessStart; a < end; a++) {
                    if (accessIsWrite[a]) {
                        int res = accessResource[a];
                        if (accessIsBuffer[a]) {
                            bufCurrentState[res] = accessState[a];
                        } else {
                            texCurrentState[res] = accessState[a];
                        }
                    }
                }
                node.execute.accept(passContext, encoder);
            }
        } finally {
            passContext.activeDevice = null;
        }
    }

    /// Forwards frame completion and idle pool sweeping to {@link #transientPool}.
    public void endFrame(long submittedFence) {
        transientPool.endFrame(submittedFence);
    }

    /// Immediately releases all pooled transient resources ({@code 0 B} pool VRAM).
    public void hibernate() {
        transientPool.hibernate();
    }

    /// Returns the statistics snapshot for the most recently compiled frame graph.
    /// Reuses the cached immutable instance when graph topology and counters are unchanged.
    public RenderGraphStats lastStats() {
        @Nullable RenderGraphStats stats = cachedStats;
        if (stats != null) {
            return stats;
        }
        if (lastTotalPasses == 0 && lastTransientTexRequested == 0) {
            cachedStats = RenderGraphStats.EMPTY;
            return RenderGraphStats.EMPTY;
        }
        var names = new ArrayList<String>(lastPassNamesCount);
        for (int i = 0; i < lastPassNamesCount; i++) {
            names.add(lastPassNames[i]);
        }
        var edges = new ArrayList<String>(lastEdgeCount);
        for (int i = 0; i < lastEdgeCount; i++) {
            String fromName = lastEdgeFromName[i] != null ? lastEdgeFromName[i] : ("pass#" + lastEdgeFrom[i]);
            String toName = lastEdgeToName[i] != null ? lastEdgeToName[i] : ("pass#" + lastEdgeTo[i]);
            edges.add(edgeLabel(lastEdgeRes[i], lastEdgeIsBuffer[i], fromName, toName));
        }
        stats = new RenderGraphStats(
                lastTotalPasses,
                lastCulledPasses,
                lastTransientTexRequested,
                lastPhysicalTexAllocated,
                lastVramSavedBytes,
                names,
                edges
        );
        cachedStats = stats;
        return stats;
    }

    /// Releases the graph's transient pool if owned by this graph.
    @Override
    public void close() {
        reset();
        if (ownsPool) {
            transientPool.close();
        }
    }

    /// Compares current compilation counters, live pass names, and live edges against the previous frame.
    /// Leaves {@link #cachedStats} untouched on an exact match so steady-state frames allocate {@code 0 B}.
    private void updateStatsCache(
            int totalPasses,
            int culledPasses,
            int transientTexRequested,
            int physicalTexAllocated,
            long vramSavedBytes
    ) {
        boolean changed = totalPasses != lastTotalPasses
                || culledPasses != lastCulledPasses
                || transientTexRequested != lastTransientTexRequested
                || physicalTexAllocated != lastPhysicalTexAllocated
                || vramSavedBytes != lastVramSavedBytes;

        int liveNameIdx = 0;
        for (int p = 0; p < passCount; p++) {
            PassNode node = passes[p];
            if (!node.live) {
                continue;
            }
            if (liveNameIdx >= lastPassNamesCount || !node.name.equals(lastPassNames[liveNameIdx])) {
                changed = true;
            }
            if (liveNameIdx == lastPassNames.length) {
                lastPassNames = Arrays.copyOf(lastPassNames, lastPassNames.length * 2);
            }
            lastPassNames[liveNameIdx++] = node.name;
        }
        if (liveNameIdx != lastPassNamesCount) {
            changed = true;
        }
        lastPassNamesCount = liveNameIdx;

        // Collect live producer-consumer resource edges in deterministic order.
        for (int t = 0; t < texCount; t++) {
            texLastWriterPass[t] = -1;
        }
        for (int b = 0; b < bufCount; b++) {
            bufLastWriterPass[b] = -1;
        }
        int edgeIdx = 0;
        for (int p = 0; p < passCount; p++) {
            PassNode node = passes[p];
            if (!node.live) {
                continue;
            }
            int end = node.accessStart + node.accessCount;
            for (int a = node.accessStart; a < end; a++) {
                if (!accessIsWrite[a] || accessPreservesPrior[a]) {
                    int res = accessResource[a];
                    boolean isBuf = accessIsBuffer[a];
                    int writer = isBuf ? bufLastWriterPass[res] : texLastWriterPass[res];
                    if (writer >= 0 && writer != p) {
                        if (edgeIdx >= lastEdgeCount
                                || lastEdgeFrom[edgeIdx] != writer
                                || lastEdgeTo[edgeIdx] != p
                                || lastEdgeRes[edgeIdx] != res
                                || lastEdgeIsBuffer[edgeIdx] != isBuf) {
                            changed = true;
                        }
                        if (edgeIdx == lastEdgeFrom.length) {
                            int n = lastEdgeFrom.length * 2;
                            lastEdgeFrom = Arrays.copyOf(lastEdgeFrom, n);
                            lastEdgeTo = Arrays.copyOf(lastEdgeTo, n);
                            lastEdgeFromName = Arrays.copyOf(lastEdgeFromName, n);
                            lastEdgeToName = Arrays.copyOf(lastEdgeToName, n);
                            lastEdgeRes = Arrays.copyOf(lastEdgeRes, n);
                            lastEdgeIsBuffer = Arrays.copyOf(lastEdgeIsBuffer, n);
                        }
                        lastEdgeFrom[edgeIdx] = writer;
                        lastEdgeTo[edgeIdx] = p;
                        lastEdgeFromName[edgeIdx] = passes[writer].name;
                        lastEdgeToName[edgeIdx] = node.name;
                        lastEdgeRes[edgeIdx] = res;
                        lastEdgeIsBuffer[edgeIdx] = isBuf;
                        edgeIdx++;
                    }
                }
            }
            for (int a = node.accessStart; a < end; a++) {
                if (accessIsWrite[a]) {
                    int res = accessResource[a];
                    if (accessIsBuffer[a]) {
                        bufLastWriterPass[res] = p;
                    } else {
                        texLastWriterPass[res] = p;
                    }
                }
            }
        }
        if (edgeIdx != lastEdgeCount) {
            changed = true;
        }
        lastEdgeCount = edgeIdx;

        lastTotalPasses = totalPasses;
        lastCulledPasses = culledPasses;
        lastTransientTexRequested = transientTexRequested;
        lastPhysicalTexAllocated = physicalTexAllocated;
        lastVramSavedBytes = vramSavedBytes;
        if (changed) {
            cachedStats = null;
        }
    }

    /// Formats one resource edge description for {@link RenderGraphStats#resourceEdges()}.
    private static String edgeLabel(int resIndex, boolean isBuffer, String fromName, String toName) {
        return fromName + " -> " + toName + (isBuffer ? " (buf#" : " (tex#") + resIndex + ")";
    }

    /// Derives the required GPU memory barrier scope for a resource state transition.
    private static @Nullable GPUBarrierScope deriveBarrierScope(
            RGResourceState prev,
            RGResourceState next,
            boolean targetIsCompute
    ) {
        if (prev == next && prev != RGResourceState.COMPUTE_WRITE) {
            return null;
        }
        return switch (prev) {
            case COMPUTE_WRITE -> switch (next) {
                case COMPUTE_WRITE -> GPUBarrierScope.COMPUTE_TO_COMPUTE;
                case SHADER_READ -> targetIsCompute
                        ? GPUBarrierScope.COMPUTE_TO_COMPUTE
                        : GPUBarrierScope.COMPUTE_TO_GRAPHICS;
                case RENDER_TARGET, DEPTH_WRITE -> GPUBarrierScope.COMPUTE_TO_GRAPHICS;
                default -> null;
            };
            case RENDER_TARGET -> switch (next) {
                case SHADER_READ -> GPUBarrierScope.RENDER_TARGET_TO_SHADER_READ;
                case COMPUTE_WRITE -> GPUBarrierScope.GRAPHICS_TO_COMPUTE;
                default -> null;
            };
            case DEPTH_WRITE -> switch (next) {
                case SHADER_READ -> GPUBarrierScope.DEPTH_WRITE_TO_SHADER_READ;
                case COMPUTE_WRITE -> GPUBarrierScope.GRAPHICS_TO_COMPUTE;
                default -> null;
            };
            default -> null;
        };
    }

    /// Appends one resource access entry to the flat graph arrays.
    private void recordAccess(int resIndex, boolean isBuffer, boolean isWrite,
                              boolean preservesPrior, RGResourceState state) {
        if (accessCount == accessResource.length) {
            int n = accessCount * 2;
            accessResource = Arrays.copyOf(accessResource, n);
            accessIsBuffer = Arrays.copyOf(accessIsBuffer, n);
            accessIsWrite = Arrays.copyOf(accessIsWrite, n);
            accessPreservesPrior = Arrays.copyOf(accessPreservesPrior, n);
            accessState = Arrays.copyOf(accessState, n);
        }
        int a = accessCount++;
        accessResource[a] = resIndex;
        accessIsBuffer[a] = isBuffer;
        accessIsWrite[a] = isWrite;
        accessPreservesPrior[a] = preservesPrior;
        accessState[a] = state;
    }

    /// Reserves a texture slot, growing parallel arrays and caching handle instances on demand.
    private int allocateTextureSlot() {
        if (texCount == texImported.length) {
            int n = texCount * 2;
            texImported = Arrays.copyOf(texImported, n);
            texExternal = Arrays.copyOf(texExternal, n);
            texPhysical = Arrays.copyOf(texPhysical, n);
            texWidth = Arrays.copyOf(texWidth, n);
            texHeight = Arrays.copyOf(texHeight, n);
            texUsageMask = Arrays.copyOf(texUsageMask, n);
            texFormat = Arrays.copyOf(texFormat, n);
            texLabel = Arrays.copyOf(texLabel, n);
            texByteSize = Arrays.copyOf(texByteSize, n);
            texInitialState = Arrays.copyOf(texInitialState, n);
            texFinalState = Arrays.copyOf(texFinalState, n);
            texCurrentState = Arrays.copyOf(texCurrentState, n);
            texFirstLivePass = Arrays.copyOf(texFirstLivePass, n);
            texLastLivePass = Arrays.copyOf(texLastLivePass, n);
            texLastWriterPass = Arrays.copyOf(texLastWriterPass, n);
            texHandles = Arrays.copyOf(texHandles, n);
        }
        int idx = texCount++;
        if (texHandles[idx] == null) {
            texHandles[idx] = new RGTextureHandle(idx);
        }
        return idx;
    }

    /// Reserves a buffer slot, growing parallel arrays and caching handle instances on demand.
    private int allocateBufferSlot() {
        if (bufCount == bufImported.length) {
            int n = bufCount * 2;
            bufImported = Arrays.copyOf(bufImported, n);
            bufExternal = Arrays.copyOf(bufExternal, n);
            bufPhysical = Arrays.copyOf(bufPhysical, n);
            bufByteSize = Arrays.copyOf(bufByteSize, n);
            bufUsageMask = Arrays.copyOf(bufUsageMask, n);
            bufHostWritable = Arrays.copyOf(bufHostWritable, n);
            bufLabel = Arrays.copyOf(bufLabel, n);
            bufInitialState = Arrays.copyOf(bufInitialState, n);
            bufFinalState = Arrays.copyOf(bufFinalState, n);
            bufCurrentState = Arrays.copyOf(bufCurrentState, n);
            bufFirstLivePass = Arrays.copyOf(bufFirstLivePass, n);
            bufLastLivePass = Arrays.copyOf(bufLastLivePass, n);
            bufLastWriterPass = Arrays.copyOf(bufLastWriterPass, n);
            bufHandles = Arrays.copyOf(bufHandles, n);
        }
        int idx = bufCount++;
        if (bufHandles[idx] == null) {
            bufHandles[idx] = new RGBufferHandle(idx);
        }
        return idx;
    }

    /// Validates that {@code handle} belongs to the current graph build.
    private int validateTexture(RGTextureHandle handle) {
        Objects.requireNonNull(handle, "handle");
        int idx = handle.index();
        if (idx < 0 || idx >= texCount) {
            throw new IllegalArgumentException("Invalid texture handle index " + idx + " (count=" + texCount + ")");
        }
        return idx;
    }

    /// Validates that {@code handle} belongs to the current graph build.
    private int validateBuffer(RGBufferHandle handle) {
        Objects.requireNonNull(handle, "handle");
        int idx = handle.index();
        if (idx < 0 || idx >= bufCount) {
            throw new IllegalArgumentException("Invalid buffer handle index " + idx + " (count=" + bufCount + ")");
        }
        return idx;
    }
}
