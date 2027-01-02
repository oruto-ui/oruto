/// Pure-Java Radiance HDR (RGBE and XYZE) image codec.
module org.glavo.oruto.image.hdr {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.image;

    exports org.glavo.oruto.image.hdr;

    provides org.glavo.oruto.image.spi.ImageCodecProvider
            with org.glavo.oruto.image.hdr.HDRImageCodecProvider;
}
