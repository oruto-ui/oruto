package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.app.AppPresenter;
import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.jetbrains.annotations.*;

/// A stable selection value independent of device generations, optionally pinned to one physical adapter.
@NotNullByDefault
public record BackendOption(String id, String label, boolean gpu, @Nullable GPUAdapterInfo adapter) {
    /// Creates a coarse backend selection option without a specific physical adapter.
    public BackendOption(String id, String label, boolean gpu) {
        this(id, label, gpu, null);
    }

    /// Uses the same labels for discovery, automatic fallback and explicit selection.
    public static BackendOption of(String id) {
        return switch (id) {
            case "cpu" -> new BackendOption(id, "Software CPU", false, null);
            case "raster" -> new BackendOption(id, "Browser Raster", false, null);
            case "webgpu" -> new BackendOption(id, "WebGPU", true, null);
            case "webgl2" -> new BackendOption(id, "WebGL2", true, null);
            case "webgpu+webgl2" -> new BackendOption(id, "WebGPU + WebGL2", true, null);
            default -> new BackendOption(id, "GPU (" + id + ")", true, null);
        };
    }

    /// Creates a selection option targeting one enumerated physical GPU adapter.
    public static BackendOption ofAdapter(GPUAdapterInfo adapter) {
        return new BackendOption(adapter.backendId(),
                AppPresenter.displayLabel(adapter.backendId(), adapter), true, adapter);
    }

    /// Resolves a consistent option from an {@link AppPresenter} backend identifier and optional adapter.
    public static BackendOption of(String id, @Nullable GPUAdapterInfo adapter, boolean includeAdapterLabel) {
        if (adapter == null || !includeAdapterLabel) {
            var base = of(id);
            return adapter == null ? base : new BackendOption(base.id(), base.label(), base.gpu(), adapter);
        }
        return ofAdapter(adapter);
    }

    /// Resolves the single active option matching both backend ID and optional physical adapter index.
    public static @Nullable BackendOption resolveActive(
            List<BackendOption> choices, String activeId, @Nullable Integer activeAdapterIndex) {
        if (activeAdapterIndex != null) {
            for (var option : choices) {
                if (option.id().equalsIgnoreCase(activeId)
                        && option.adapter() != null
                        && option.adapter().adapterIndex() == activeAdapterIndex) {
                    return option;
                }
            }
        }
        @Nullable BackendOption firstIdMatch = null;
        for (var option : choices) {
            if (option.id().equalsIgnoreCase(activeId)) {
                if (option.adapter() == null) return option;
                if (firstIdMatch == null) firstIdMatch = option;
            }
        }
        return firstIdMatch;
    }
}
