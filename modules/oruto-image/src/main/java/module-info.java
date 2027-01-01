/// Image decoding, encoding and pixel storage contracts.
module org.glavo.oruto.image {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.base;

    exports org.glavo.oruto.image;
    exports org.glavo.oruto.image.spi;

    uses org.glavo.oruto.image.spi.ImageCodecProvider;
}
