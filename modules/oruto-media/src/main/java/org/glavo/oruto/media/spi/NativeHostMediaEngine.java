package org.glavo.oruto.media.spi;

import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.spi.nativeview.NativeViewHandle;
import org.jetbrains.annotations.NotNullByDefault;

/// Playback using a platform child for video presentation.
@NotNullByDefault
@SuppressWarnings("exports")
public interface NativeHostMediaEngine extends MediaEngine {
    /// Connects a live native slot and replays outstanding requests.
    void attach(NativeViewHandle handle);
    /// Releases the current slot while retaining the player.
    void detach();
    /// Changes video scaling and cropping.
    void setFit(ImageFit fit);
}
