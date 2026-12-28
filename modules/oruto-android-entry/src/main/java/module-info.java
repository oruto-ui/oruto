/// GraalVM Native Image C ABI entry points forwarding Android Activity events to [org.glavo.oruto.platform.android.AndroidPlatformHost].
module org.glavo.oruto.android.entry {
    requires static org.jetbrains.annotations;
    requires static org.graalvm.nativeimage;
    requires static org.graalvm.word;
    requires transitive org.glavo.oruto.platform.android;

    exports org.glavo.oruto.android.entry;
}
