/// Pure-Java animated GIF87a and GIF89a image codec with streaming LZW and palette quantization.
module org.glavo.oruto.image.gif {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.image;

    exports org.glavo.oruto.image.gif;

    provides org.glavo.oruto.image.spi.ImageCodecProvider
            with org.glavo.oruto.image.gif.GIFImageCodecProvider;
}
