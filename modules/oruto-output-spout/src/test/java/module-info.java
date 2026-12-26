/// Protocol and cross-device tests.
open module org.glavo.oruto.output.spout.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.output.spout;
    requires org.glavo.oruto.gpu.d3d11;
    requires org.glavo.oruto.render.gpu;
    uses org.glavo.oruto.spi.output.SharedTextureOutputProvider;
}
