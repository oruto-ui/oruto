/// Direct DRM/KMS presentation for Linux and FreeBSD consoles.
module org.glavo.oruto.platform.kms {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires org.glavo.oruto.nativeinput;
    requires transitive org.glavo.oruto.spi;
    exports org.glavo.oruto.platform.kms;
    provides org.glavo.oruto.spi.host.PlatformHostProvider with org.glavo.oruto.platform.kms.KMSPlatformHostProvider;
}
