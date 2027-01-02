/// Pure-Java ICO icon and CUR cursor multi-image codec.
module org.glavo.oruto.image.ico {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.image;
    requires org.glavo.oruto.image.bmp;

    exports org.glavo.oruto.image.ico;

    uses org.glavo.oruto.image.spi.ImageCodecProvider;

    provides org.glavo.oruto.image.spi.ImageCodecProvider
            with org.glavo.oruto.image.ico.ICOImageCodecProvider;
}
