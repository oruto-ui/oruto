/// Browser-presented raster surfaces on a JVM host.
module cloud.oruto.platform.web {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.spi;
    requires cloud.oruto.image;
    requires cloud.oruto.shader;

    exports cloud.oruto.platform.web;
    provides cloud.oruto.spi.host.PlatformHostProvider with cloud.oruto.platform.web.WebPlatformHostProvider;
}
