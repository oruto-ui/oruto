open module cloud.oruto.platform.macos.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.platform.macos;
    requires cloud.oruto.gpu.metal;
    requires cloud.oruto.core;
    requires cloud.oruto.render.cpu;
    uses cloud.oruto.spi.host.PlatformHostProvider;
}
