package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional native capability for OS-level modal input blocking and blocked-parent attention cues.
///
/// Authoritative modal gating always lives in {@code WindowManager}; platforms with native window
/// enable/disable semantics (such as Win32 {@code EnableWindow}) mirror core's computed blocked state here.
@NotNullByDefault
public interface WindowModalityCapability {
    /// Updates whether the native surface rejects direct OS input while blocked by a modal window.
    void setNativeInputBlocked(boolean blocked);

    /// Draws user attention to this blocking modal window (e.g., taskbar flash, alert sound, or raise).
    void requestAttention();
}
