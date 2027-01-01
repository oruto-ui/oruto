plugins {
    id("oruto.java-library")
}

tasks.test {
    jvmArgs("--enable-native-access=org.glavo.oruto.win32.abi")
}
