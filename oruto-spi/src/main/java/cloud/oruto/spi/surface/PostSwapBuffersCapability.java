package cloud.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional handoff to the host after a successful native buffer swap.
@NotNullByDefault
@SuppressWarnings("exports")
public interface PostSwapBuffersCapability {
    /// Submits the newly swapped front buffer for display on the presentation thread.
    void postSwapBuffers();
}
