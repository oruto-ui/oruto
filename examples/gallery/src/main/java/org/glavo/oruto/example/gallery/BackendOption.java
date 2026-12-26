package org.glavo.oruto.example.gallery;

import org.jetbrains.annotations.*;
/// A stable selection value independent of device generations.
@SuppressWarnings("exports")
@NotNullByDefault
public record BackendOption(String id, String label, boolean gpu) {
    /// Uses the same labels for discovery, automatic fallback and explicit selection.
    public static BackendOption of(String id) {
        return switch (id) {
            case "cpu" -> new BackendOption(id, "Software CPU", false);
            case "raster" -> new BackendOption(id, "Browser Raster", false);
            case "webgpu" -> new BackendOption(id, "WebGPU", true);
            case "webgl2" -> new BackendOption(id, "WebGL2", true);
            case "webgpu+webgl2" -> new BackendOption(id, "WebGPU + WebGL2", true);
            default -> new BackendOption(id, "GPU (" + id + ")", true);
        };
    }
}
