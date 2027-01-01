/// Optional OS-native image codec plugin using Java 25 FFM with zero bundled native libraries.
module org.glavo.oruto.image.system {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.image;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.win32.abi;

    exports org.glavo.oruto.image.system;

    provides org.glavo.oruto.image.spi.ImageCodecProvider
            with org.glavo.oruto.image.system.SystemImageCodecProvider;
}
