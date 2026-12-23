package cloud.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Backend family reported by a device.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuBackendKind {
    /// D3d11.
    D3D11,
    /// Vulkan.
    VULKAN,
    /// Metal.
    METAL,
    /// Gles3.
    GLES3,
    /// Webgpu.
    WEBGPU,
    /// Mock.
    MOCK
}
