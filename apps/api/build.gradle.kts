plugins {
	kotlin("jvm") version "2.4.21"
	kotlin("plugin.spring") version "2.4.21"
	id("org.springframework.boot") version "4.2.1"
	id("io.spring.dependency-management") version "1.1.7"
}

group = "org.ustami"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(21)
	}
}

repositories {
	mavenCentral()
}

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.springframework.boot:spring-boot-starter-jdbc")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	implementation("org.flywaydb:flyway-database-postgresql")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	implementation("tools.jackson.module:jackson-module-kotlin")
	// Anki packages are SQLite databases, the newer ones compressed with Zstandard.
	implementation("org.xerial:sqlite-jdbc:3.55.0.0")
	implementation("com.github.luben:zstd-jni:1.6.0-3")
	// Cards of imported decks are HTML from strangers.
	implementation("org.jsoup:jsoup:1.24.1")
	runtimeOnly("org.postgresql:postgresql")
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.testcontainers:testcontainers-postgresql")
	testImplementation("org.springframework.boot:spring-boot-starter-flyway-test")
	testImplementation("org.springframework.boot:spring-boot-starter-jdbc-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
	compilerOptions {
		freeCompilerArgs.addAll("-Xjsr305=strict")
	}
}

tasks.withType<Test> {
	useJUnitPlatform()
	testLogging { events("passed", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// Cards from the real model for a list of phrases, to compare prompts and models. The key comes from OPENAI_API_KEY,
// USTAMI_SAMPLE_SIZE and USTAMI_SAMPLE_EFFORT try another number of phrases per call and another reasoning effort.
// ./gradlew phraseCards --args="/path/phrases.txt en /path/cards.json"
tasks.register<JavaExec>("phraseCards") {
	classpath = sourceSets["test"].runtimeClasspath
	mainClass = "org.ustami.PhraseSampleKt"
}

// Feedback and grades from the real model for the letters in src/test/resources/letters.json, next to the grades their author expects.
// The arguments are the file for the answers, the number of reviews of each letter, the language and, to review only some letters, their ids.
// ./gradlew letterGrades --args="/path/grades.json 3 en"
tasks.register<JavaExec>("letterGrades") {
	classpath = sourceSets["test"].runtimeClasspath
	mainClass = "org.ustami.LetterSampleKt"
}
