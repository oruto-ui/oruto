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

val access = "--add-exports=org.glavo.oruto.platform.android/org.glavo.oruto.platform.android.internal=org.glavo.oruto.platform.android.tests"
tasks.compileTestJava { options.compilerArgs.add(access) }
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(access, "--enable-native-access=org.glavo.oruto.platform.android")
}
