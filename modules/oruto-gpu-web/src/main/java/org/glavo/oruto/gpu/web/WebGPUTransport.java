package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered delivery of one canvas's GPU batches. A transport may serve successive device generations.
@NotNullByDefault
public interface WebGPUTransport {
    /// The only surface for which this transport accepts swapchains.
    Surface surface();

    /// Routing identifier written to the packet header.
    default long surfaceId() { return surface().surfaceId(); }

    /// Whether to keep upload mirrors to reduce traffic across a network connection.
    default boolean incrementalUploads() { return true; }

    /// Returns false while the consumer has too many outstanding frames.
    boolean acquire(WebGPUDevice device);

    /// Delivers an immutable GPU_BATCH packet. Report completion with {@link WebGPUDevice#complete(long)}.
    void send(WebGPUDevice device, long fence, byte @Unmodifiable [] packet);

    /// Called when an allocation exceeds the negotiated texture limit.
    default void unsupported(WebGPUDevice device) {}

    /// Retires this generation's resources without affecting a replacement device.
    void release(WebGPUDevice device);

    /// Shared 2-in-flight fence flow-control state used by both remote WebSocket and local Wasm transports.
    @NotNullByDefault
    final class InFlightQueue {
        /// Maximum number of concurrent unacknowledged canvas submissions.
        public static final int MAX_IN_FLIGHT = 2;

        /// Fence identifier of the most recent submission.
        private long sent;
        /// Whether acquisition stalled waiting for a prior fence to complete.
        private boolean stalled;

        /// Creates an empty queue.
        public InFlightQueue() {}

        /// Returns {@code true} if fewer than {@value #MAX_IN_FLIGHT} submissions remain outstanding.
        public boolean acquire(long completedFence) {
            stalled = sent - completedFence >= MAX_IN_FLIGHT;
            return !stalled;
        }

        /// Validates capacity and records {@code fence} as the latest in-flight submission.
        public void recordSend(long completedFence, long fence, String fullMessage) {
            if (sent - completedFence >= MAX_IN_FLIGHT) {
                throw new IllegalStateException(fullMessage);
            }
            sent = fence;
        }

        /// Updates stalled state after {@code completedFence} advances, returning {@code true} if a stalled caller should wake.
        public boolean onCompleted(long completedFence) {
            if (!stalled || sent - completedFence >= MAX_IN_FLIGHT) {
                return false;
            }
            stalled = false;
            return true;
        }

        /// Returns the fence identifier of the most recent submission.
        public long lastSentFence() {
            return sent;
        }

        /// Clears the stalled flag when a device generation is retired.
        public void reset() {
            stalled = false;
        }
    }
}
