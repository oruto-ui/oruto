/// Portable SDL ABI checks and optional native smoke tests.
open module org.glavo.oruto.platform.sdl3.tests {
    uses org.glavo.oruto.spi.host.PlatformHostProvider;
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.platform.sdl3;
}
