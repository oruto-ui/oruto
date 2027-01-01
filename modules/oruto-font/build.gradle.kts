plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-image"))
    testRuntimeOnly(project(":oruto-image-png"))
    testImplementation(project(":oruto-core"))
}

exportInternalsToTests(
    "org.glavo.oruto.font/org.glavo.oruto.font.internal=org.glavo.oruto.font.tests",
    "org.glavo.oruto.font/org.glavo.oruto.font.internal.hint=org.glavo.oruto.font.tests"
)
useModularMainJarInTests()

tasks.test {
    systemProperty("java.io.tmpdir", temporaryDir.absolutePath)
}

configurations.consumable("mongolianFontAsset") {
    outgoing.artifact(layout.projectDirectory.file("src/test/resources/org/glavo/oruto/font/tests/fonts/NotoSansMongolian-Regular.ttf"))
}

configurations.consumable("mongolianFontLicense") {
    outgoing.artifact(layout.projectDirectory.file("src/test/resources/org/glavo/oruto/font/tests/fonts/OFL.txt"))
}
