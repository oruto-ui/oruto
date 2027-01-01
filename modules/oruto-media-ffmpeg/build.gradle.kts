plugins { id("oruto.java-library") }

dependencies {
    api(project(":oruto-media"))
    testImplementation(project(":oruto-test"))
}
