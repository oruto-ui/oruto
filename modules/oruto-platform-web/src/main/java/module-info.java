/// Browser-presented raster surfaces on a JVM host.
module org.glavo.oruto.platform.web {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.spi;
    requires org.glavo.oruto.gpu.web;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.image.png;
    requires org.glavo.oruto.shader;

    exports org.glavo.oruto.platform.web;
    provides org.glavo.oruto.spi.host.PlatformHostProvider with org.glavo.oruto.platform.web.WebPlatformHostProvider;
}
