plugins { id("oruto.java-library") }

dependencies {
    implementation(project(":oruto-base"))
    testRuntimeOnly(libs.jetbrains.annotations)
}
