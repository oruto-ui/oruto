open module org.glavo.oruto.image.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.image;

    provides org.glavo.oruto.image.spi.ImageCodecProvider with
            org.glavo.oruto.image.tests.TestCodecProvider,
            org.glavo.oruto.image.tests.ImageCodecRegistryConvenienceTest.LowPriorityTestProvider,
            org.glavo.oruto.image.tests.ImageCodecRegistryConvenienceTest.HighPriorityTestProvider;
}
