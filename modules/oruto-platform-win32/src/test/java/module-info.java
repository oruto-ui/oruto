/// Black-box desktop integration tests.
@SuppressWarnings("module")
open module org.glavo.oruto.platform.win32.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.platform.win32;
    requires org.glavo.oruto.nativeinput;
    requires org.glavo.oruto.platform.win32.demo;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.test;
}
