package org.glavo.oruto.test;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.CommitSnapshot;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.EditApplyResult;
import org.glavo.oruto.core.control.TextEditTransaction;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.UINavigationEvent;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.core.input.HitTestEntry;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.ActionDispatchStatus;
import org.glavo.oruto.core.semantics.CallerRole;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.semantics.SemanticActionRequest;
import org.glavo.oruto.core.semantics.SemanticNode;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.semantics.SemanticsBus;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import org.glavo.oruto.render.cpu.CPURenderer;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import java.time.Duration;
import java.util.function.LongSupplier;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A writer-thread UI host with explicit virtual time, semantic queries and CPU rendering.
@NotNullByDefault
public final class HeadlessTestPlatform implements AutoCloseable {
    /// Upper bound on each virtual animation step.
    private static final long STEP = 16_000_000L;
    /// Headless UI writer.
    private final UIRuntime runtime;
    /// Whether this driver owns the mounted runtime.
    private final boolean owned;
    /// Assets used for automatic frame checks.
    private final SceneRenderResources resources;
    /// Kept active for the lifetime of the host.
    private final SemanticsBus.Subscription subscription;
    /// Reuses scratch memory across golden captures.
    private final CPURenderer renderer = new CPURenderer();
    /// Worker results returned to the writer at the next virtual frame.
    private final ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
    /// Clock to restore when releasing a borrowed runtime.
    private final LongSupplier previousClock;
    /// Prevents an unbounded immediate callback chain from freezing virtual time.
    private int stationaryTurns;
    /// Monotonic virtual timestamp.
    private long now;

    /// Enables semantic projection before the first mount.
    private HeadlessTestPlatform(UIRuntime runtime, SceneRenderResources resources, boolean owned) {
        this.runtime = runtime;
        this.resources = resources;
        this.owned = owned;
        now = runtime.frameTimeNanos();
        previousClock = runtime.monotonicClock();
        runtime.setMonotonicClock(this::nowNanos);
        subscription = runtime.semanticsBus().subscribe(patch -> {});
    }

    /// Starts at zero virtual nanoseconds without opening a window.
    public static HeadlessTestPlatform create(Size viewportSize, float scaleFactor, Color backgroundColor) {
        var runtime = new UIRuntime();
        runtime.configureViewport(viewportSize, scaleFactor, backgroundColor);
        return new HeadlessTestPlatform(runtime, SceneRenderResources.EMPTY, true);
    }

    /// Borrows a mounted, idle headless session on its writer thread. The caller retains ownership.
    public static HeadlessTestPlatform attach(UIRuntime runtime, SceneRenderResources resources) {
        Objects.requireNonNull(runtime.lastScene(), "Expected a mounted session");
        return new HeadlessTestPlatform(runtime, Objects.requireNonNull(resources), false);
    }

    /// Rasterizes and releases a frame using the attached application assets.
    public void renderFrame() {
        renderPixels(resources).close();
    }

    /// Exposes the host for custom batch, ticker and diagnostic operations.
    public UIRuntime runtime() {
        return runtime;
    }

    /// Mounts using default environment values.
    public void mount(Widget root) {
        mount(root, Environment.empty());
    }

    /// Publishes the first logical frame without advancing the clock.
    public void mount(Widget root, Environment env) {
        runtime.mount(root, env.containsLocal(Environment.UI_EXECUTOR) ? env
                : env.with(Environment.UI_EXECUTOR, completions::add));
        commit();
    }

    /// Drives one pending frame at the current timestamp, returning null when idle.
    public @Nullable CommitSnapshot commit() {
        @Nullable Runnable next;
        while ((next = completions.poll()) != null) runtime.runEventBatch(next);
        if (runtime.nextDeadlineNanos() <= now) runtime.dispatchDueDeadlines(now);
        return runtime.commitFrame(now);
    }

    /// Elapsed virtual time.
    public long nowNanos() {
        return now;
    }

    /// Converts a nonnegative wait into a fixed clock deadline.
    private long deadline(Duration delta) {
        if (delta.isNegative()) throw new IllegalArgumentException("Negative virtual duration");
        return Math.addExact(now, delta.toNanos());
    }

    /// Stops at the next alarm even between frames, skipping idle time in one step.
    private void step(long end) {
        long due = runtime.nextDeadlineNanos();
        if (due > now) stationaryTurns = 0;
        else if (++stationaryTurns > 256) throw new IllegalStateException("Deadline cascade stalled virtual time");
        boolean active = runtime.hasPendingWork() || !completions.isEmpty();
        if (!active && (due == Long.MAX_VALUE || due > end)) {
            now = end;
            return;
        }
        long frame = active ? now + Math.min(STEP, end - now) : end;
        now = Math.max(now, Math.min(frame, due));
        commit();
    }

    /// Advances by the exact duration in steps of at most 16 ms while work is pending.
    public void advanceTime(Duration delta) {
        long end = deadline(delta);
        while (now < end) step(end);
    }

    /// Uses a one-second virtual deadline.
    public CommitSnapshot awaitCommit(long targetCommitVersion) {
        return awaitCommit(targetCommitVersion, Duration.ofSeconds(1));
    }

    /// Stops at the requested publication even if animations are still active.
    public CommitSnapshot awaitCommit(long targetCommitVersion, Duration maxVirtualWait) {
        if (targetCommitVersion < 1) throw new IllegalArgumentException("Expected a positive commit version");
        long end = deadline(maxVirtualWait);
        while (runtime.commitVersion() < targetCommitVersion && now < end) step(end);
        if (runtime.commitVersion() >= targetCommitVersion) return Objects.requireNonNull(runtime.lastSnapshot());
        throw new AssertionError("Timed out awaiting commit " + targetCommitVersion
                + ", currentCommitVersion=" + runtime.commitVersion() + ", pendingDirtyMask=" + runtime.pendingDirtyMask()
                + ", activeTickers=" + runtime.activeTickers() + ", lastFailure=" + runtime.lastFailure());
    }

    /// Looks up the first tagged target in document order.
    public @Nullable SemanticNode findByTestTag(String testTag) {
        for (var node : runtime.semanticsBus().nodes()) if (testTag.equals(node.testTag())) return node;
        return null;
    }

    /// Requires a visible semantic target.
    public SemanticNode requireByTestTag(String testTag) {
        @Nullable SemanticNode result = findByTestTag(testTag);
        if (result == null) throw new AssertionError("No node with test tag " + testTag);
        return result;
    }

    /// Looks up a published target by role and accessible name.
    public @Nullable SemanticNode findByRoleAndName(SemanticRole role, String name) {
        for (var node : runtime.semanticsBus().nodes()) if (role == node.role() && name.equals(node.name())) return node;
        return null;
    }

    /// Looks up the first tagged target in the unmerged raw semantic tree.
    public @Nullable SemanticNode findUnmergedByTestTag(String testTag) {
        for (var node : runtime.semanticsBus().unmergedNodes()) if (testTag.equals(node.testTag())) return node;
        return null;
    }

    /// Snapshots all matching nodes in the merged semantic tree, including independent control parts.
    public @Unmodifiable List<SemanticNode> findAll(Predicate<SemanticNode> predicate) {
        return runtime.semanticsBus().nodes().stream().filter(predicate).toList();
    }

    /// Snapshots all matching nodes in the unmerged raw semantic tree.
    public @Unmodifiable List<SemanticNode> findAllUnmerged(Predicate<SemanticNode> predicate) {
        return runtime.semanticsBus().unmergedNodes().stream().filter(predicate).toList();
    }

    /// Performs a widget-defined custom semantic action using {@link CallerRole#TEST_HARNESS}.
    public ActionDispatchStatus performCustomAction(SemanticNode node, String customActionId) {
        var status = runtime.semanticsBus().dispatchCustomAction(
                node.semanticId(), node.mountId(), customActionId, CallerRole.TEST_HARNESS);
        if (status == ActionDispatchStatus.EXECUTED) {
            if (!runtime.hasPendingWork()) runtime.requestCommit(DirtyDomain.SEMANTICS);
            commit();
        }
        return status;
    }

    /// Performs a parameterless test action.
    public ActionDispatchStatus performAction(SemanticNode node, SemanticAction action) {
        return performAction(node, action, null, CallerRole.TEST_HARNESS);
    }

    /// Performs a test action with an optional argument or a parameterless action with a caller role.
    public ActionDispatchStatus performAction(SemanticNode node, SemanticAction action, @Nullable Object arg) {
        if (arg instanceof CallerRole caller) return performAction(node, action, null, caller);
        return performAction(node, action, arg, CallerRole.TEST_HARNESS);
    }

    /// Checks the supplied identity and caller privileges before mutation.
    public ActionDispatchStatus performAction(SemanticNode node, SemanticAction action, @Nullable Object arg,
                                               CallerRole caller) {
        var request = new SemanticActionRequest(node.semanticId(), node.mountId(), action, arg, caller);
        var status = runtime.semanticsBus().dispatch(request);
        if (status == ActionDispatchStatus.EXECUTED) {
            if (!runtime.hasPendingWork()) runtime.requestCommit(DirtyDomain.SEMANTICS);
            commit();
        }
        return status;
    }

    /// Dispatches against the currently presented geometry.
    private void pointer(float x, float y, PointerKind kind, PointerAction action) {
        var hits = Objects.requireNonNull(runtime.lastHitTestSnapshot(), "Mount a root before sending input");
        runtime.inputDispatcher().dispatch(new PointerEvent(1, kind, action, x, y, now,
                hits.surfaceGeneration(), hits.commitVersion()));
        commit();
    }

    /// Clicks at logical viewport coordinates.
    public void click(float x, float y) {
        pointer(x, y, PointerKind.MOUSE, PointerAction.DOWN);
        pointer(x, y, PointerKind.MOUSE, PointerAction.UP);
    }

    /// Revalidates the semantic identity before clicking the visible center.
    public void click(SemanticNode target) {
        var hits = Objects.requireNonNull(runtime.lastHitTestSnapshot());
        @Nullable SemanticNode live = runtime.semanticsBus().node(target.semanticId());
        if (live == null || !live.mountId().equals(target.mountId())) throw new AssertionError("Expired target");
        var box = live.bounds();
        for (var entry : hits.entries()) {
            if (entry.mountId().equals(live.mountId()) && entry.partId() == live.partId()) {
                if (hits.isBlocked(entry.widget(), entry.partId())) throw new AssertionError("Blocked target");
                box = box.intersect(entry.clipBounds());
                break;
            }
        }
        if (box.isEmpty()) throw new AssertionError("Target outside the visible clip");
        @Nullable HitTestEntry hit = hits.hitTest(box.centerX(), box.centerY(), PointerKind.MOUSE);
        if (hit == null || !hit.mountId().equals(live.mountId()) || hit.partId() != live.partId()) {
            throw new AssertionError("Target center is not reachable");
        }
        click(box.centerX(), box.centerY());
    }

    /// Drags a single pointer along a straight path with a fixed step count.
    public void drag(float x0, float y0, float x1, float y1, int steps, PointerKind kind) {
        if (steps <= 0) throw new IllegalArgumentException("Nonpositive step count");
        pointer(x0, y0, kind, PointerAction.DOWN);
        for (int i = 0; i < steps; i++) {
            float fraction = (i + 1f) / steps;
            pointer(Math.fma(x1 - x0, fraction, x0), Math.fma(y1 - y0, fraction, y0), kind, PointerAction.MOVE);
        }
        pointer(x1, y1, kind, PointerAction.UP);
    }

    /// Moves without pressing any button.
    public void movePointer(float x, float y, PointerKind kind) {
        pointer(x, y, kind, PointerAction.MOVE);
    }

    /// Routes a single controller or rotary intent at the current virtual time.
    public void sendNavigation(UINavigationAction action) {
        runtime.inputDispatcher().dispatch(new UINavigationEvent(action, false, 1, now));
        commit();
    }

    /// Sends one key press and release to the live focus target.
    public void pressKey(PhysicalKey key, int modifiers, @Nullable String text) {
        @Nullable var logical = text != null && !text.isEmpty()
                ? org.glavo.oruto.core.input.LogicalKey.of(text)
                : org.glavo.oruto.core.input.LogicalKey.named(key);
        runtime.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, key, logical, null, false, text, modifiers, now));
        runtime.inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, key, logical, null, false, null, modifiers, now));
        commit();
    }

    /// Applies a transaction to an attached single-line or multiline client.
    public EditApplyResult applyTextEdit(TextInputClient input, TextEditTransaction tx) {
        if (!(input instanceof Widget widget) || !widget.isMounted() || runtime.semanticsBus().node(widget, null) == null) {
            return EditApplyResult.REJECTED_INVALID_SESSION;
        }
        var result = new EditApplyResult[1];
        runtime.runEventBatch(() -> result[0] = input.applyTextEdit(tx));
        commit();
        return result[0];
    }

    /// Renders a caller-owned straight-alpha sRGB surface.
    public PixelBuffer renderPixels(SceneRenderResources resources) {
        var scene = Objects.requireNonNull(runtime.lastScene(), "No published scene");
        int w = Math.round(scene.viewportSize().width() * scene.scaleFactor());
        int h = Math.round(scene.viewportSize().height() * scene.scaleFactor());
        var pixels = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        try {
            var target = CPURenderTarget.of(pixels.segment(), w, h, pixels.strideBytes(), ScenePixelFormat.RGBA8_UNORM,
                    SceneAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(scene, target, resources);
            return pixels;
        } catch (RuntimeException | Error failure) {
            pixels.close();
            throw failure;
        }
    }

    /// Encodes the latest published scene with the pure-Java PNG codec.
    public byte[] renderPNG(SceneRenderResources resources) {
        try (var pixels = renderPixels(resources)) {
            return ImageCodecRegistry.builder()
                    .register(new org.glavo.oruto.image.png.PNGImageCodecProvider())
                    .build()
                    .encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
        }
    }

    /// Releases driver resources and retires the tree only for an owned runtime.
    @Override
    public void close() {
        try {
            subscription.close();
        } finally {
            try {
                if (owned) runtime.close();
                else if (!runtime.isClosed()) runtime.setMonotonicClock(previousClock);
            } finally {
                renderer.trimScratchMemory();
            }
        }
    }
}
