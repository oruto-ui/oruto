/// Public discovery contracts.
open module cloud.oruto.demo.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.base;
    requires cloud.oruto.spi;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.core;
    requires cloud.oruto.demo;

    uses cloud.oruto.spi.host.PlatformHostProvider;
    uses cloud.oruto.spi.gpu.GpuHalProvider;
}
