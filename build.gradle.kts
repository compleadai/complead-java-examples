plugins {
    java
    id("org.springframework.boot") version "4.2.1"
}

group = "ai.complead.examples"
version = "0.1.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

val compleadVersion = "0.1.0-preview.7"

dependencies {
    implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("ai.complead:complead-name-screening:$compleadVersion")
    implementation("ai.complead:complead-customer-risk-assessment:$compleadVersion")
    implementation("ai.complead:complead-transaction-fraud-monitoring:$compleadVersion")
    implementation("ai.complead:complead-signals:$compleadVersion")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.mockito:mockito-junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile> {
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}


// Mockito is loaded as an agent so the JDK does not warn about it attaching itself.
val mockitoAgent = configurations.create("mockitoAgent")

dependencies {
    mockitoAgent(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))
    mockitoAgent("org.mockito:mockito-core") { isTransitive = false }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("-javaagent:${mockitoAgent.asPath}", "-Xshare:off")
}
