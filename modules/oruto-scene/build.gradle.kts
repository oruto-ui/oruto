plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-spi"))
}

exportInternalsToTests(
    "org.glavo.oruto.scene/org.glavo.oruto.scene.raster=org.glavo.oruto.scene.tests",
    "org.glavo.oruto.scene/org.glavo.oruto.scene.strips=org.glavo.oruto.scene.tests"
)
