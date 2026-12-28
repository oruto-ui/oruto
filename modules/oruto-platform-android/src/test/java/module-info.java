/// Desktop-runnable tests for the native Android platform host.
open module org.glavo.oruto.platform.android.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.platform.android;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.test;
    uses org.glavo.oruto.spi.host.PlatformHostProvider;
}
