dependencies {
    api(project(":platform-core"))
    implementation("com.fasterxml.jackson.core:jackson-databind:2.19.2")
    testImplementation(project(":tools:provider-simulator"))
}
