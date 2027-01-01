open module org.glavo.oruto.audio.system.tests {
    requires static org.jetbrains.annotations;
    requires org.glavo.oruto.audio;
    requires org.glavo.oruto.audio.system;
    requires org.junit.jupiter.api;

    uses org.glavo.oruto.audio.spi.AudioBackendProvider;
}
