plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-core"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}

exportInternalsToTests("org.glavo.oruto.platform.android/org.glavo.oruto.platform.android.internal=org.glavo.oruto.platform.android.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.platform.android")
}
