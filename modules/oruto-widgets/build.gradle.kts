plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-core"))
    api(project(":oruto-theme"))
    testImplementation(project(":oruto-widgets-collection"))
    testImplementation(project(":oruto-widgets-editor"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
    testRuntimeOnly(project(":oruto-image-png"))
}

sourceSets.test {
    java.srcDir("src/parity/java")
}
