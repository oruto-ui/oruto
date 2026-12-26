package org.glavo.oruto.scene.raster;

import java.util.Objects;
import java.util.function.IntConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Bounded shared helpers for synchronous rasterization. Each client owns its per-lane scratch.
@NotNullByDefault
public final class RasterWorkers {
    /// Includes the caller. Any idle helpers can be shared by unrelated renderers.
    private static final int LIMIT = 8;
    /// Requested concurrency including lane zero on the calling thread.
    private final int parallelism;
    /// Drains available work with the given exclusive lane index.
    private final IntConsumer action;
    /// Failure published before the last helper leaves the frame.
    private volatile @Nullable Throwable failure;

    /// Creates a reusable single-caller dispatcher. The action must work with lane zero alone.
    public RasterWorkers(int parallelism, IntConsumer action) {
        if (parallelism < 1) throw new IllegalArgumentException("Parallelism must be positive");
        this.parallelism = Math.min(LIMIT, parallelism);
        this.action = Objects.requireNonNull(action);
    }

    /// Default maximum number of concurrent lanes, including the calling thread.
    public static int recommended() {
        return Math.min(4, Runtime.getRuntime().availableProcessors());
    }

    /// Number of scratch slots needed for this client.
    public int parallelism() {
        return parallelism;
    }

    /// Uses idle helpers without queueing behind other renderers. Returns only after every lane exits.
    public void run(int requested) {
        int lanes = Math.min(requested, parallelism);
        if (lanes <= 1) {
            action.accept(0);
            return;
        }
        int mask = 0;
        failure = null;
        try {
            for (int i = 1; i < lanes; i++) {
                if (Pool.helpers[i - 1].offer(this)) mask |= 1 << i;
            }
            invoke(0);
        } finally {
            boolean interrupted = false;
            for (int i = 1; i < lanes; i++) {
                if ((mask & (1 << i)) != 0) interrupted |= Pool.helpers[i - 1].await(this);
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
        @Nullable Throwable error = failure;
        failure = null;
        if (error instanceof RuntimeException ex) throw ex;
        if (error instanceof Error ex) throw ex;
    }

    /// Captures errors until the caller can safely release borrowed frame data.
    private void invoke(int lane) {
        try {
            action.accept(lane);
        } catch (RuntimeException | Error ex) {
            failure = ex;
        }
    }

    /// No helper threads are created during initialization or single-lane use.
    @NotNullByDefault
    private static final class Pool {
        /// Fixed slots so a renderer can reuse each lane's workspace.
        static final Helper @Unmodifiable [] helpers = new Helper[LIMIT - 1];

        static {
            for (int i = 0; i < helpers.length; i++) helpers[i] = new Helper(i + 1);
        }

        /// No instances.
        private Pool() {}
    }

    /// Executes at most one assignment at a time and retires after an idle interval.
    @NotNullByDefault
    private static final class Helper implements Runnable {
        /// Unique nonzero workspace index.
        private final int lane;
        /// Active thread, or null before startup and after retirement.
        private @Nullable Thread thread;
        /// Assignment retained only until the action completes.
        private @Nullable RasterWorkers client;

        /// Binds the exclusive workspace index.
        Helper(int lane) {
            this.lane = lane;
        }

        /// Never waits for another client's frame to finish.
        synchronized boolean offer(RasterWorkers job) {
            if (client != null) return false;
            if (thread == null) {
                thread = Thread.ofPlatform().daemon(true).inheritInheritableThreadLocals(false)
                        .name("Oruto raster " + lane).start(this);
            }
            client = job;
            notifyAll();
            return true;
        }

        /// Completes the handoff even if interrupted while waiting for borrowed memory.
        synchronized boolean await(RasterWorkers job) {
            boolean interrupted = false;
            while (client == job) {
                try {
                    wait();
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
            return interrupted;
        }

        /// Sleeps without retaining the previous frame on the thread stack.
        @Override
        public void run() {
            while (next()) {
                // Each assignment has its own stack frame.
            }
        }

        /// Accepts one assignment or retires the worker while holding its slot lock.
        private boolean next() {
            RasterWorkers job;
            synchronized (this) {
                if (client == null) {
                    try {
                        wait(30000);
                    } catch (InterruptedException ignored) {
                        // An idle helper can retire immediately.
                    }
                }
                if (client == null) {
                    thread = null;
                    return false;
                }
                job = client;
            }
            try {
                job.invoke(lane);
            } finally {
                synchronized (this) {
                    client = null;
                    notifyAll();
                }
            }
            return true;
        }
    }
}
