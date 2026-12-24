/// Protocol and cross-device tests.
open module cloud.oruto.output.spout.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.output.spout;
    requires cloud.oruto.gpu.d3d11;
    requires cloud.oruto.render.gpu;
    uses cloud.oruto.spi.output.SharedTextureOutputProvider;
}
