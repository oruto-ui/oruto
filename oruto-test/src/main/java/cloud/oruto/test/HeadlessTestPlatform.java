package cloud.oruto.test;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.CommitSnapshot;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.EditApplyResult;
import cloud.oruto.core.control.TextEditTransaction;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.control.TextInputClient;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.input.HitTestEntry;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.PointerKind;
import cloud.oruto.core.semantics.ActionDispatchStatus;
import cloud.oruto.core.semantics.CallerRole;
import cloud.oruto.core.semantics.SemanticAction;
import cloud.oruto.core.semantics.SemanticActionRequest;
import cloud.oruto.core.semantics.SemanticNode;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.semantics.SemanticsBus;
import cloud.oruto.image.AlphaMode;
import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageCodecRegistry;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.CpuRenderTarget;
import cloud.oruto.render.cpu.CpuRenderer;
import cloud.oruto.render.cpu.RenderResources;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// A writer-thread UI host with explicit virtual time, semantic queries and CPU rendering.
@SuppressWarnings("exports")
@NotNullByDefault
public final class HeadlessTestPlatform implements AutoCloseable {
    /// Upper bound on each virtual animation step.
    private static final long STEP = 16_000_000L;
    /// Headless UI writer.
    private final UiRuntime runtime = new UiRuntime();
    /// Kept active for the lifetime of the host.
    private final SemanticsBus.Subscription subscription;
    /// Reuses scratch memory across golden captures.
    private final CpuRenderer renderer = new CpuRenderer();
    /// Worker results returned to the writer at the next virtual frame.
    private final ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
    /// Monotonic virtual timestamp.
    private long now;

    /// Enables semantic projection before the first mount.
    private HeadlessTestPlatform(Size size, float scale, Color background) {
        runtime.configureViewport(size, scale, background);
        subscription = runtime.semanticsBus().subscribe(patch -> {});
    }

    /// Starts at zero virtual nanoseconds without opening a window.
    public static HeadlessTestPlatform create(Size viewportSize, float scaleFactor, Color backgroundColor) {
        return new HeadlessTestPlatform(viewportSize, scaleFactor, backgroundColor);
    }

    /// Exposes the host for custom batch, ticker and diagnostic operations.
    public UiRuntime runtime() {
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

    /// Steps one active frame or skips the remainder of an idle interval.
    private void step(long end) {
        if (!runtime.hasPendingWork() && completions.isEmpty()) {
            now = end;
            return;
        }
        now += Math.min(STEP, end - now);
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

    /// Snapshots all matching nodes, including independent control parts.
    public @Unmodifiable List<SemanticNode> findAll(Predicate<SemanticNode> predicate) {
        return runtime.semanticsBus().nodes().stream().filter(predicate).toList();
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

    /// Sends one key press and release to the live focus target.
    public void pressKey(PhysicalKey key, int modifiers, @Nullable String text) {
        runtime.inputDispatcher().dispatch(new KeyEvent(KeyAction.DOWN, key, text, modifiers, now));
        runtime.inputDispatcher().dispatch(new KeyEvent(KeyAction.UP, key, null, modifiers, now));
        commit();
    }

    /// Applies one input-method transaction to an active field in this host.
    public EditApplyResult applyTextEdit(TextInput input, TextEditTransaction tx) {
        return applyTextEdit((TextInputClient) input, tx);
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
    public PixelBuffer renderPixels(RenderResources resources) {
        var scene = Objects.requireNonNull(runtime.lastScene(), "No published scene");
        int w = Math.round(scene.viewportSize().width() * scene.scaleFactor());
        int h = Math.round(scene.viewportSize().height() * scene.scaleFactor());
        var pixels = PixelBuffer.allocateHeap(w, h, PixelFormat.RGBA8_UNORM, AlphaMode.STRAIGHT, ColorSpace.SRGB);
        try {
            var target = CpuRenderTarget.of(pixels.segment(), w, h, pixels.strideBytes(), CpuPixelFormat.RGBA8_UNORM,
                    CpuAlphaMode.STRAIGHT, ColorSpace.SRGB);
            renderer.render(scene, target, resources);
            return pixels;
        } catch (RuntimeException | Error failure) {
            pixels.close();
            throw failure;
        }
    }

    /// Encodes the latest published scene with the built-in PNG codec.
    public byte[] renderPng(RenderResources resources) {
        try (var pixels = renderPixels(resources)) {
            return ImageCodecRegistry.withBuiltins().encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
        }
    }

    /// Retires the mounted tree and all retained render resources.
    @Override
    public void close() {
        subscription.close();
        try {
            runtime.close();
        } finally {
            renderer.trimScratchMemory();
        }
    }
}
