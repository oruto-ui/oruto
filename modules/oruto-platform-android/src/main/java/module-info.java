/// Native Android (API 26+) platform host backed by NDK FFM bindings and an Activity host bridge.
module org.glavo.oruto.platform.android {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.platform.android;

    provides org.glavo.oruto.spi.host.PlatformHostProvider
            with org.glavo.oruto.platform.android.AndroidPlatformHostProvider;
}
