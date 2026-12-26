/// Black-box tests of the browser platform.
open module cloud.oruto.platform.web.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires java.net.http;
    requires cloud.oruto.platform.web;
    requires cloud.oruto.widgets;
    requires cloud.oruto.test;
    requires cloud.oruto.core;
    requires cloud.oruto.render.cpu;
    requires cloud.oruto.render.gpu;
    requires cloud.oruto.image;

    requires cloud.oruto.webview;
}
