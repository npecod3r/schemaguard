plugins {
    java
    application
}

group = "dev.portfolio"
version = "0.1.0"

java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }
application { mainClass = "dev.portfolio.schemaguard.SchemaGuard" }

repositories { mavenCentral() }

dependencies {
    implementation("info.picocli:picocli:4.7.7")
    implementation("io.swagger.parser.v3:swagger-parser:2.1.34")
    implementation("com.fasterxml.jackson.core:jackson-databind:2.19.2")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.assertj:assertj-core:3.27.4")
}

tasks.withType<Test> { useJUnitPlatform() }
tasks.withType<JavaCompile> { options.encoding = "UTF-8" }
tasks.jar {
    manifest { attributes["Main-Class"] = application.mainClass.get() }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
}
