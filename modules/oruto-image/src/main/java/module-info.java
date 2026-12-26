module cloud.oruto.image {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;

    exports cloud.oruto.image;
    exports cloud.oruto.image.spi;

    uses cloud.oruto.image.spi.ImageCodecProvider;
}
