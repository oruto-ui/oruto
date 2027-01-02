plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    api(project(":oruto-shader"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-image"))
    testRuntimeOnly(project(":oruto-image-png"))
}

exportInternalsToTests(
    "org.glavo.oruto.scene/org.glavo.oruto.scene.strips=org.glavo.oruto.render.gpu.tests",
    "org.glavo.oruto.render.gpu/org.glavo.oruto.render.gpu.internal=org.glavo.oruto.render.gpu.tests"
)
