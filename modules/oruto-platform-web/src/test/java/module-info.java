/// Black-box tests of the browser platform.
open module org.glavo.oruto.platform.web.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires java.net.http;
    requires org.glavo.oruto.platform.web;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.test;
    requires org.glavo.oruto.core;
    requires org.glavo.oruto.render.cpu;
    requires org.glavo.oruto.render.gpu;
    requires org.glavo.oruto.image;

    requires org.glavo.oruto.webview;
    requires org.glavo.oruto.media;
}
