plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-terminal"))
    testImplementation(project(":oruto-test"))
}

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.terminal.pty")
}
