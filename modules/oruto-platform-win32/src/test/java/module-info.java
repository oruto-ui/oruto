/// Black-box desktop integration tests.
@SuppressWarnings("module")
open module cloud.oruto.platform.win32.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.platform.win32;
    requires cloud.oruto.demo.win32;
    requires cloud.oruto.core;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.image;
    requires cloud.oruto.test;
}
