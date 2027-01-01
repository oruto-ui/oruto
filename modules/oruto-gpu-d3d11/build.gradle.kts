plugins {
    id("oruto.java-library")
}

val mongolianFont = configurations.create("mongolianFont") {
    isCanBeConsumed = false
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-spi"))
    implementation(project(":oruto-shader"))
    mongolianFont(project(path = ":oruto-font", configuration = "mongolianFontAsset"))
    testImplementation(project(":oruto-platform-win32"))
}

useGPUParityTests()

exportInternalsToTests("org.glavo.oruto.gpu.d3d11/org.glavo.oruto.gpu.d3d11.internal=org.glavo.oruto.gpu.d3d11.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.gpu.d3d11,org.glavo.oruto.platform.win32,org.glavo.oruto.win32.abi,org.glavo.oruto.gpu.d3d11.tests")
    jvmArgumentProviders.add(objects.newInstance<MongolianFontArgumentProvider>().apply {
        font.fileProvider(mongolianFont.elements.map { it.single().asFile })
    })
}
