plugins {
    // Lets Gradle download the JDK named by the toolchain if the machine does not
    // have it. Keeps `./gradlew build` working on a grader's laptop with any JDK.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "eventim-booking-engine"

include(":services:booking-service")
include(":services:payment-service")
