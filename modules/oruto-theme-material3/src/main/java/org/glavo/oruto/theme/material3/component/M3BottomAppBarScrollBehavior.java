package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.scroll.NestedScrollConnection;
import org.glavo.oruto.core.scroll.NestedScrollDelta;
import org.glavo.oruto.core.scroll.NestedScrollSource;
import org.glavo.oruto.core.scroll.NestedScrollVelocity;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Nested scroll behavior sliding {@link M3BottomAppBarWidget} off the bottom viewport edge on
/// downward scroll and revealing it on upward scroll with zero idle cost at rest.
@NotNullByDefault
public final class M3BottomAppBarScrollBehavior {
    /// Scroll hide policy for {@link M3BottomAppBarWidget}.
    @NotNullByDefault
    public enum Mode {
        /// Keeps the bottom app bar permanently visible at offset {@code 0}.
        PINNED,
        /// Translates the bar down by {@code [0..barHeight]} while scrolling down and reveals on scroll up.
        EXIT_ON_SCROLL
    }

    /// Fling velocity threshold (dp/s) biasing endpoint snap direction.
    private static final double SNAP_VELOCITY_THRESHOLD = 200d;

    /// Active scroll hide mode.
    private final Mode mode;
    /// Vertical slide offset in logical pixels ({@code 0} = visible, {@code barHeight} = hidden).
    private final FloatSignal offset = Signal.ofFloat(0f);
    /// Maximum slide distance matching the bar height.
    private float maxOffset = M3BottomAppBarWidget.HEIGHT;
    /// Spring driver settling partial offsets cleanly on fling end.
    private final SpringDriver settle = new SpringDriver(DirtyDomain.PAINT);
    /// Nested scroll connection installed on an enclosing container wrapping body and bottom bar.
    private final NestedScrollConnection connection = new Connection();
    /// Owning mounted bar widget providing ticker lifetime and reduced-motion preferences.
    private @Nullable Widget owner;

    /// Creates a behavior with the supplied mode.
    private M3BottomAppBarScrollBehavior(Mode mode) {
        this.mode = Objects.requireNonNull(mode, "mode");
        this.settle.onStep(() -> offset.set(Math.clamp(settle.value(), 0f, maxOffset)));
    }

    /// Creates a pinned behavior that never slides off-screen.
    public static M3BottomAppBarScrollBehavior pinned() {
        return new M3BottomAppBarScrollBehavior(Mode.PINNED);
    }

    /// Creates an exit-on-scroll behavior translating the bar downward on downward scroll.
    public static M3BottomAppBarScrollBehavior exitOnScroll() {
        return new M3BottomAppBarScrollBehavior(Mode.EXIT_ON_SCROLL);
    }

    /// Returns the active scroll mode.
    public Mode mode() {
        return mode;
    }

    /// Returns the reactive translation offset signal in {@code [0..maxOffset]}.
    public ReadableFloatSignal offsetSignal() {
        return offset;
    }

    /// Returns the current vertical translation offset in logical pixels.
    public float offset() {
        return offset.peek();
    }

    /// Returns the {@link NestedScrollConnection} to attach to the enclosing scrollable scaffold.
    public NestedScrollConnection nestedScrollConnection() {
        return connection;
    }

    /// Updates the bar height limit without performing redundant reactive writes during mount.
    void maxOffset(float height) {
        maxOffset = Math.max(0f, height);
        float clamped = Math.clamp(offset.peek(), 0f, maxOffset);
        if (clamped != offset.peek()) {
            offset.set(clamped);
        }
    }

    /// Attaches the owning bar widget for settle animation lifetimes.
    void attachOwner(Widget bar) {
        if (this.owner != bar) {
            settle.detach();
            this.owner = bar;
        }
    }

    /// Releases owner references and cancels settle ticks on unmount.
    void detachOwner(Widget bar) {
        if (this.owner == bar) {
            settle.detach();
            this.owner = null;
        }
    }

    /// Snaps partial hide offset to either visible ({@code 0}) or hidden ({@code maxOffset}).
    private void snapToEndpoint(double velocityY) {
        if (mode == Mode.PINNED || maxOffset <= 0f) return;
        float current = offset.peek();
        if (current <= 0.01f || current >= maxOffset - 0.01f) return;
        float target;
        if (velocityY > SNAP_VELOCITY_THRESHOLD) target = maxOffset;
        else if (velocityY < -SNAP_VELOCITY_THRESHOLD) target = 0f;
        else target = current >= maxOffset * 0.5f ? maxOffset : 0f;

        @Nullable Widget bar = owner;
        if (bar == null || !bar.isMounted() || !bar.animationsEnabled()) {
            settle.snap(target);
            offset.set(target);
        } else {
            settle.snap(current);
            settle.animateTo(bar, target, (float) velocityY, SpringSpec.SNAPPY);
        }
    }

    /// Connection translating the bar concurrently with vertical scroll travel.
    @NotNullByDefault
    private final class Connection implements NestedScrollConnection {
        @Override
        public NestedScrollDelta onPreScroll(NestedScrollDelta available, NestedScrollSource source) {
            if (mode == Mode.PINNED || available.dy() == 0d || maxOffset <= 0f) {
                return NestedScrollDelta.ZERO;
            }
            settle.stop();
            float prev = offset.peek();
            float next = Math.clamp(prev + (float) available.dy(), 0f, maxOffset);
            if (next != prev) {
                offset.set(next);
            }
            // Observe vertical travel without starving the scrolling body viewport.
            return NestedScrollDelta.ZERO;
        }

        @Override
        public NestedScrollVelocity onPostFling(NestedScrollVelocity consumed, NestedScrollVelocity available) {
            snapToEndpoint(available.vy());
            return NestedScrollVelocity.ZERO;
        }
    }
}
