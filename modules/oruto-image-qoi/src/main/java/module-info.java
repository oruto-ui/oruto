/// Quite OK Image (QOI) codec for Oruto.
module org.glavo.oruto.image.qoi {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.image;

    exports org.glavo.oruto.image.qoi;

    provides org.glavo.oruto.image.spi.ImageCodecProvider
            with org.glavo.oruto.image.qoi.QOIImageCodecProvider;
}
