plugins {
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

// 1.21.3 (Boot 3.5.7 default) speaks Docker API 1.32, which Docker Engine 29+ rejects.
extra["testcontainers.version"] = "1.21.4"

dependencies {
    implementation(project(":platform-core"))
    implementation(project(":adapters:bureau-sandbox"))
    implementation(project(":adapters:bureau-cibil"))
    implementation(project(":adapters:kyc-sandbox"))
    implementation(project(":adapters:aadhaar-sandbox"))
    implementation(project(":adapters:aa-sandbox"))
    implementation(project(":adapters:sms-sandbox"))
    implementation(project(":adapters:kyc-protean"))
    implementation(project(":adapters:aa-setu"))

    implementation("org.springframework.boot:spring-boot-starter-web")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.flywaydb:flyway-core")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation("com.github.librepdf:openpdf:2.0.3")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation(project(":tools:provider-simulator"))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:postgresql")
}
