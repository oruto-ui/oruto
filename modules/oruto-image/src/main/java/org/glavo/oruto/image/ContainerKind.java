package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Organization of images in a container.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ContainerKind {
    /// One still image.
    SINGLE,
    /// A timed sequence of frames.
    ANIMATED,
    /// Independent entries such as icon resolutions.
    MULTI_IMAGE
}
