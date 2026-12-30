package org.glavo.oruto.app;

import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Outcome of a runtime GPU backend or physical adapter switch attempt.
///
/// - {@code switched == true}: the active backend or physical adapter changed successfully.
/// - {@code switched == false, message == null}: already running on the requested backend and adapter (no-op).
/// - {@code switched == false, message != null}: switch rejected or failed; {@code message} describes the cause.
@NotNullByDefault
public record GPUSwitchResult(
        boolean switched,
        String activeBackendId,
        String activeBackendLabel,
        @Nullable GPUAdapterInfo activeAdapter,
        @Nullable String message) {}
