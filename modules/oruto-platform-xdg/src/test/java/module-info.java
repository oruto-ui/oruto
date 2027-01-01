/// Portable contracts and optional XDG session tests.
open module org.glavo.oruto.platform.xdg.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.platform.xdg;
    requires org.glavo.oruto.nativeinput;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;
    requires org.glavo.oruto.gpu.vulkan;
    uses org.glavo.oruto.spi.host.PlatformHostProvider;
}
