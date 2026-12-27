/// Desktop media backend tests.
open module org.glavo.oruto.media.mpv.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.media.mpv;
    requires org.glavo.oruto.test;
    requires org.glavo.oruto.render.cpu;
    uses org.glavo.oruto.media.spi.MediaBackendProvider;
}
