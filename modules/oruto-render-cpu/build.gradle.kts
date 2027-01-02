plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    testImplementation(project(":oruto-image"))
    testRuntimeOnly(project(":oruto-image-png"))
    testImplementation(project(":oruto-core"))
}

sourceSets.test { java.srcDir("src/parity/java") }

exportInternalsToTests(
    "org.glavo.oruto.scene/org.glavo.oruto.scene.strips=org.glavo.oruto.render.cpu.tests",
    "org.glavo.oruto.render.cpu/org.glavo.oruto.render.cpu.internal.kernel=org.glavo.oruto.render.cpu.tests"
)
