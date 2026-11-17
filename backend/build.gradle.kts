plugins {
    java
    id("org.springframework.boot") version "4.1.1"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.scare"
version = "0.0.1-SNAPSHOT"
description = "backend"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    val jjwtVersion = "0.13.0"

    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-mail")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.1.1")
    implementation("io.jsonwebtoken:jjwt-api:$jjwtVersion")
    runtimeOnly("io.jsonwebtoken:jjwt-impl:$jjwtVersion")
    runtimeOnly("io.jsonwebtoken:jjwt-jackson:$jjwtVersion")
    runtimeOnly("com.mysql:mysql-connector-j")
    runtimeOnly("org.postgresql:postgresql")
    runtimeOnly("com.google.cloud.sql:postgres-socket-factory:1.31.0")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    runtimeOnly("com.h2database:h2")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

// Keep the original team's migration files as the single source of schema history.
tasks.processResources {
    from(rootProject.file("../database/migrations")) {
        include("V*__*.sql")
        into("db/migration")
    }
}

tasks.test {
    // Regression tests must never pick up an external DB profile from the shell.
    systemProperty("spring.profiles.active", "h2")
}

tasks.register<Test>("dbMappingTest") {
    description = "Checks existing mappings and record API against a disposable external database."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter {
        includeTestsMatching("*DatabaseMappingTests")
        includeTestsMatching("*EmailVerificationIntegrationTests")
        includeTestsMatching("*ExerciseRecordIntegrationTests")
        includeTestsMatching("*ExerciseRecordStatisticsIntegrationTests")
        includeTestsMatching("*RecordSaveLifecycleIntegrationTests")
        includeTestsMatching("*RoutineManagementIntegrationTests")
        includeTestsMatching("*RoutineExecutionIntegrationTests")
        includeTestsMatching("*RoutineProgressIntegrationTests")
    }
    outputs.upToDateWhen { false }
    doFirst {
        val profile = providers.environmentVariable("DB_TEST_PROFILE").orNull
        require(profile in listOf("mysql", "postgresql")) {
            "DB_TEST_PROFILE must be mysql or postgresql."
        }
        require(providers.environmentVariable("DB_TEST_ALLOW_SCHEMA_CREATE").orNull == "true") {
            "Use a disposable database only; DB_TEST_ALLOW_SCHEMA_CREATE=true is required."
        }
        systemProperty("spring.profiles.active", profile!!)
        // This override exists only in the explicitly opted-in test JVM.
        systemProperty("spring.jpa.hibernate.ddl-auto", "create-drop")
        systemProperty("spring.flyway.enabled", "false")
        systemProperty("user.timezone", "Asia/Seoul")
    }
}
