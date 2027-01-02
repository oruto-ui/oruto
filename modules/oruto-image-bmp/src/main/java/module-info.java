/// Pure-Java BMP and DIB image codec.
module org.glavo.oruto.image.bmp {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.image;

    exports org.glavo.oruto.image.bmp;

    provides org.glavo.oruto.image.spi.ImageCodecProvider
            with org.glavo.oruto.image.bmp.BMPImageCodecProvider;
}
