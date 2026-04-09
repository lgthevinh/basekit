plugins {
    id("java")
}

group = "org.thingai.platform"
version = ""

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.10.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    implementation("org.xerial:sqlite-jdbc:3.43.2.0")
    implementation("com.zaxxer:HikariCP:5.1.0")
    implementation("org.slf4j:slf4j-simple:2.0.9") // Simple implementation of slf4j
    implementation("com.google.code.gson:gson:2.13.2")

    implementation(files("../build/libs/applicationbase.jar"))
}

tasks.test {
    useJUnitPlatform()
}