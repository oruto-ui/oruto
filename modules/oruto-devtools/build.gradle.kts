plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-core"))
    implementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}
