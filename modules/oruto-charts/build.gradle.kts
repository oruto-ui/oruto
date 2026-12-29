plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-scene"))
    api(project(":oruto-text"))
    api(project(":oruto-core"))
    api(project(":oruto-theme"))
    api(project(":oruto-3d"))
    testImplementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-print"))
    testImplementation(project(":oruto-test"))
}
