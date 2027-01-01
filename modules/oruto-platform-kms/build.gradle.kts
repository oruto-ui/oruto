plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    implementation(project(":oruto-native-input"))
    api(project(":oruto-spi"))
}

exportInternalsToTests("org.glavo.oruto.platform.kms/org.glavo.oruto.platform.kms.internal=org.glavo.oruto.platform.kms.tests")
useModularMainJarInTests()

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.platform.kms")
}
