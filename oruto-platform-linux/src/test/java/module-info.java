/// Portable contracts and optional Linux session tests.
open module cloud.oruto.platform.linux.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.platform.linux;
    requires cloud.oruto.core;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.render.gpu;
    requires cloud.oruto.gpu.vulkan;
    uses cloud.oruto.spi.host.PlatformHostProvider;
}
