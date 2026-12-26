plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-win32-abi"))
    api(project(":oruto-tui"))
}
