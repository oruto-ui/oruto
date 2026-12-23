plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-scene"))
    testImplementation(project(":oruto-image"))
}
