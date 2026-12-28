/// Headless and mock-Android integration tests for the mobile demo application.
open module org.glavo.oruto.example.android.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.example.android;
    requires org.glavo.oruto.platform.android;
    requires org.glavo.oruto.spi;
    requires org.glavo.oruto.app;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.test;

    uses org.glavo.oruto.platform.android.AndroidAppEntryPoint;
}
