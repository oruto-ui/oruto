open module cloud.oruto.image.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.image;

    provides cloud.oruto.image.spi.ImageCodecProvider with cloud.oruto.image.tests.TestCodecProvider;
}
