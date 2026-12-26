/// Direct DRM/KMS presentation for Linux and FreeBSD consoles.
module cloud.oruto.platform.kms {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.spi;
    exports cloud.oruto.platform.kms;
    provides cloud.oruto.spi.host.PlatformHostProvider with cloud.oruto.platform.kms.KmsPlatformHostProvider;
}
