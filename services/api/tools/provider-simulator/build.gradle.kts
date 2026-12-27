// Stand-in for provider servers in tests and local demos. Never a dependency of the app.
plugins { application }

application { mainClass.set("com.cvp.tools.simulator.ProviderSimulator") }

dependencies {
    implementation("com.fasterxml.jackson.core:jackson-databind:2.19.2")
}
