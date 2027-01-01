/// Native Android (API 26+) platform host backed by NDK FFM bindings and an Activity host bridge.
@SuppressWarnings("module")
module org.glavo.oruto.platform.android {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.nativeabi;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.platform.android;
    exports org.glavo.oruto.platform.android.internal.bridge to org.glavo.oruto.android.entry;

    uses org.glavo.oruto.platform.android.AndroidAppEntryPoint;

    provides org.glavo.oruto.spi.host.PlatformHostProvider
            with org.glavo.oruto.platform.android.AndroidPlatformHostProvider;
}
