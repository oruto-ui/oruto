open module org.glavo.oruto.platform.macos.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.platform.macos;
    requires org.glavo.oruto.macos.objc;
    requires org.glavo.oruto.gpu.metal;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.render.cpu;
    uses org.glavo.oruto.spi.host.PlatformHostProvider;
}
