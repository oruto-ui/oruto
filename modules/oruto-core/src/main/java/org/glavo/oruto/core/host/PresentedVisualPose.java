package org.glavo.oruto.core.host;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;

/// Latest successful composition sample, detached from the render thread's workspaces.
@NotNullByDefault
record PresentedVisualPose(long commitVersion, long presentationId, EvaluatedPose pose) {
    /// Static scenes use the pump's ordinary commit version without allocating a publication.
    static final PresentedVisualPose EMPTY = new PresentedVisualPose(0, 0, EvaluatedPose.EMPTY);
}
