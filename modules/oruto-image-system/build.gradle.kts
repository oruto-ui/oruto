plugins {
    id("oruto.java-library")
}

description = "Optional OS-native FFM image codecs (AVIF, HEIF, WebP, JXL, GIF, BMP, ICO)"

dependencies {
    api(project(":oruto-image"))
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    testImplementation(project(":oruto-image-png"))
}

exportInternalsToTests("org.glavo.oruto.image.system/org.glavo.oruto.image.system.internal=org.glavo.oruto.image.system.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.image.system")
}
