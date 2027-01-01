plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-native-abi"))
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-base"))
}

val access = "--add-exports=org.glavo.oruto.platform.kms/org.glavo.oruto.platform.kms.internal=org.glavo.oruto.platform.kms.tests"
tasks.compileTestJava { options.compilerArgs.add(access) }
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(access, "--enable-native-access=org.glavo.oruto.platform.kms")
}
