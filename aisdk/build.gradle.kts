plugins {
    id("java")
}

group = "org.thingai.base.ai"
version = ""

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.10.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")

    implementation("org.xerial:sqlite-jdbc:3.43.2.0")
    implementation("com.zaxxer:HikariCP:5.1.0")

    implementation(files("../build/libs/applicationbase.jar"))
    implementation(files("../edgeplatform/build/libs/edgeplatform.jar"))
}

tasks.test {
    useJUnitPlatform()
}

// MSVC import library is a link-time artifact — not needed at runtime.
tasks.jar {
    exclude("native/**/*.lib")
}

// Fails the build if a triplet folder is missing its expected native binary.
tasks.register("verifyNativeExtensions") {
    doLast {
        val nativeDir = file("src/main/resources/native")
        if (!nativeDir.isDirectory) {
            throw GradleException("Missing src/main/resources/native")
        }
        val expected = mapOf(
            "linux-x86_64"   to "vector.so",
            "linux-aarch64"  to "vector.so",
            "windows-x86_64" to "vector.dll"
        )
        val missing = expected.filter { (triplet, file) ->
            !nativeDir.resolve(triplet).resolve(file).isFile
        }
        if (missing.isNotEmpty()) {
            throw GradleException("Missing native binaries: $missing")
        }
    }
}

tasks.named("processResources") {
    dependsOn("verifyNativeExtensions")
}