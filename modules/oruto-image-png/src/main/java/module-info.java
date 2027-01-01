/// PNG image codec for Oruto.
module org.glavo.oruto.image.png {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.image;

    exports org.glavo.oruto.image.png;

    provides org.glavo.oruto.image.spi.ImageCodecProvider
            with org.glavo.oruto.image.png.PNGImageCodecProvider;
}
