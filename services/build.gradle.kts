plugins {
    id("org.springframework.boot") version "4.1.3" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
    kotlin("jvm") version "2.3.21" apply false
    kotlin("plugin.spring") version "2.3.21" apply false
    kotlin("plugin.jpa") version "2.3.21" apply false
    id("org.openapi.generator") version "7.14.0" apply false
}

subprojects {
    group = "ee.tlu"
    version = "0.2.0"
    repositories { mavenCentral() }
}
