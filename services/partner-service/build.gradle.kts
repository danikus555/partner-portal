import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    kotlin("jvm")
    kotlin("plugin.spring")
    kotlin("plugin.jpa")
    id("org.openapi.generator")
    jacoco
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(21) }
}

// API first: the contract in api/partner-service.yaml is the source of truth.
// Controllers implement the generated interfaces; DTOs are generated too.
val openApiSpec = rootProject.layout.projectDirectory.file("../api/partner-service.yaml")
val generatedDir = layout.buildDirectory.dir("generated/openapi")

openApiGenerate {
    generatorName.set("kotlin-spring")
    inputSpec.set(openApiSpec.asFile.absolutePath)
    outputDir.set(generatedDir.get().asFile.absolutePath)
    apiPackage.set("ee.tlu.partnerservice.api")
    modelPackage.set("ee.tlu.partnerservice.api.model")
    modelNameSuffix.set("Dto")
    configOptions.set(
        mapOf(
            "interfaceOnly" to "true",
            "skipDefaultInterface" to "true",
            "useSpringBoot3" to "true",
            "useTags" to "true",
            "useBeanValidation" to "true",
            "documentationProvider" to "none",
            "annotationLibrary" to "none",
            "enumPropertyNaming" to "UPPERCASE",
            "serializationLibrary" to "jackson",
            "dateLibrary" to "java8",
            "exceptionHandler" to "false",
            "gradleBuildFile" to "false",
            "sourceFolder" to "src/main/kotlin",
        ),
    )
}

sourceSets["main"].kotlin.srcDir(generatedDir.map { it.dir("src/main/kotlin") })

tasks.named("compileKotlin") { dependsOn("openApiGenerate") }

// The frontend container and local tooling read the same spec from the classpath.
tasks.named<ProcessResources>("processResources") {
    from(openApiSpec) { into("static"); rename { "openapi.yaml" } }
}

dependencies {
    implementation(project(":platform"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-client")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // Swagger UI over the contract; switched off unless API_DOCS_ENABLED=true
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.2.1")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.flywaydb:flyway-database-postgresql")
    // PDF reports (Apache License 2.0)
    implementation("org.apache.pdfbox:pdfbox:3.0.5")
    runtimeOnly("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
    testImplementation("io.mockk:mockk:1.14.5")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.4.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

tasks.withType<Test> {
    useJUnitPlatform()
    finalizedBy(tasks.jacocoTestReport)
}

tasks.jacocoTestReport {
    reports { xml.required = true; html.required = true }
    classDirectories.setFrom(
        files(classDirectories.files.map { fileTree(it) { exclude("ee/tlu/partnerservice/api/**") } }),
    )
}

// only the executable Spring Boot jar is needed
tasks.named<Jar>("jar") { enabled = false }
