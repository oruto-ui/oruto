/// Portable contracts and optional XDG session tests.
open module cloud.oruto.platform.xdg.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.platform.xdg;
    requires cloud.oruto.core;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.render.gpu;
    requires cloud.oruto.gpu.vulkan;
    uses cloud.oruto.spi.host.PlatformHostProvider;
}
