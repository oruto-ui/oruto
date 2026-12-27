package org.glavo.oruto.media.mpv;

import org.jetbrains.annotations.NotNullByDefault;

/// Outcome of a library and client API probe.
@NotNullByDefault
@SuppressWarnings("exports")
public enum MpvProbeStatus {
    /// All required symbols and a usable client were found.
    OK,
    /// No matching file or system library was found.
    NOT_FOUND,
    /// The selected directory or executable lacks a shared library.
    NO_LIBMPV_IN_DIRECTORY,
    /// The binary cannot run on this process architecture.
    WRONG_ARCHITECTURE,
    /// A dependent library could not be resolved.
    MISSING_DEPENDENCIES,
    /// Required client features or symbols are missing.
    INCOMPATIBLE_ABI,
    /// Loading or initialization failed for another reason.
    LOAD_FAILED
}
