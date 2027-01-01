package org.glavo.oruto.app;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Encapsulates GPU candidate cursor, remote WebGPU/WebGL2 negotiation, device-loss recovery,
/// and software fallback transitions extracted from {@link AppPresenter}.
@NotNullByDefault
final class AppBackendSwitcher {
    /// Host callbacks supplied by {@link AppPresenter}.
    @NotNullByDefault
    interface Callbacks {
        void openGPU(GPUBackend factory);
        void closeGPU();
        boolean hasGPUSession();
        boolean isGPUDeviceLost();
        boolean submitGPU(Scene scene, @Nullable EvaluatedPose pose, @Nullable DamageRegion damage, long presentationId);
        boolean presentCPU(Surface surface, Scene scene, @Nullable EvaluatedPose pose, @Nullable DamageRegion damage);
        void publishRemoteReady(GPUBackend factory);
        void publishCandidateReady(GPUBackend factory);
        void publishBackend(String id);
        void resetSurface();
        void disableFallback();
        boolean hasCPUProvider();
    }

    /// Ordered hardware backend candidates.
    private volatile @Unmodifiable List<GPUBackend> candidates;
    /// Current cursor inside {@link #candidates}.
    private int candidateIndex;

    /// Creates a switcher over the ordered backend candidate list.
    AppBackendSwitcher(@Unmodifiable List<GPUBackend> candidates) {
        this.candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
    }

    /// Returns the immutable candidate list shared with secondary windows.
    @Unmodifiable List<GPUBackend> candidates() {
        return candidates;
    }

    /// Replaces the ordered candidate list.
    void setCandidates(@Unmodifiable List<GPUBackend> next) {
        this.candidates = List.copyOf(Objects.requireNonNull(next, "next"));
    }

    /// Returns the current cursor inside {@link #candidates}.
    int candidateIndex() {
        return candidateIndex;
    }

    /// Updates the current cursor inside {@link #candidates}.
    void setCandidateIndex(int index) {
        this.candidateIndex = index;
    }

    /// Exhausts GPU candidates before the fallback presenter commits to software.
    boolean presentGPU(Scene scene, @Nullable EvaluatedPose pose,
                       @Nullable DamageRegion damage, long presentationId, Callbacks cb) {
        while (candidateIndex < candidates.size()) {
            if (!cb.hasGPUSession()) {
                var next = candidates.get(candidateIndex);
                try {
                    cb.openGPU(next);
                } catch (IllegalStateException | UnsupportedOperationException | GPUDeviceLostException unavailable) {
                    advanceCandidate(cb);
                    continue;
                }
                cb.publishCandidateReady(next);
                damage = null;
            }
            try {
                if (cb.submitGPU(scene, pose, damage, presentationId)) return true;
            } catch (GPUDeviceLostException lost) {
                // Retry the same submission against a fresh surface.
            }
            cb.closeGPU();
            advanceCandidate(cb);
        }
        return false;
    }

    /// Presents through negotiated browser remote WebGPU/WebGL2, falling back to raster PNG on loss.
    boolean presentRemote(RemoteGPUCapability capability, boolean preferRemoteGPU, Surface window,
                          Scene scene, @Nullable EvaluatedPose pose, @Nullable DamageRegion damage,
                          long presentationId, Callbacks cb) {
        if (!cb.hasGPUSession() && !capability.isRemoteGPUReady()) cb.publishBackend("raster");
        if (cb.hasGPUSession() && (cb.isGPUDeviceLost() || !capability.isRemoteGPUReady())) {
            cb.closeGPU();
            damage = null;
            cb.publishBackend("raster");
        }
        if (preferRemoteGPU && capability.isRemoteGPUReady()) {
            try {
                if (!cb.hasGPUSession()) {
                    @Nullable var factory = capability.createRemoteGPUBackend();
                    if (factory == null) return cb.presentCPU(window, scene, pose, null);
                    cb.openGPU(factory);
                    cb.publishRemoteReady(factory);
                    damage = null;
                }
                return cb.submitGPU(scene, pose, damage, presentationId);
            } catch (GPUDeviceLostException lost) {
                return recover(true, window, scene, pose, presentationId, cb);
            }
        }
        return cb.presentCPU(window, scene, pose, damage);
    }

    /// Releases failed GPU state and paints the replacement software frame cleanly.
    boolean recover(boolean remote, Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                    long presentationId, Callbacks cb) {
        cb.closeGPU();
        if (!remote) {
            cb.disableFallback();
            cb.publishBackend("cpu");
            cb.resetSurface();
        } else {
            cb.publishBackend("raster");
        }
        if (!cb.hasCPUProvider()) return false;
        return cb.presentCPU(surface, scene, pose, null);
    }

    /// Advances to the next candidate and resets flip-model surface ownership if more remain.
    private void advanceCandidate(Callbacks cb) {
        if (++candidateIndex < candidates.size()) cb.resetSurface();
    }
}
