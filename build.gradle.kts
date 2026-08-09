plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spring.dependency.management) apply false
}

allprojects {
    group = "io.eventim"
    version = providers.gradleProperty("appVersion").getOrElse("0.1.0-SNAPSHOT")
}

// Only the leaf projects are real builds. ":services" is a grouping node and the
// root is a container; applying `java` to either produces empty jars.
configure(subprojects.filter { it.buildFile.exists() }) {
    apply(plugin = "java")

    repositories {
        mavenCentral()
    }

    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion = JavaLanguageVersion.of(21)
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.compilerArgs.add("-parameters")
    }

    // Leave exactly one artifact in build/libs. The plain jar is unused, and its
    // presence makes `COPY build/libs/*.jar` in the Dockerfiles ambiguous.
    plugins.withId("org.springframework.boot") {
        tasks.named<Jar>("jar") { enabled = false }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("passed", "skipped", "failed")
        }
    }
}
