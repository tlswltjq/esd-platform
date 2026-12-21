plugins {
    // Kotlin 버전은 Spring Boot 4.1.3이 관리하는 버전(kotlin.version)과 맞춘다.
    kotlin("jvm") version "2.3.21"
    // Kotlin 클래스는 기본이 final이다. Spring이 프록시를 만들 수 있게 @Component 계열 클래스를 open으로 연다.
    kotlin("plugin.spring") version "2.3.21"
    // JPA 엔티티에 인자 없는 생성자를 만들어 준다. Hibernate가 엔티티를 만들 때 필요하다.
    kotlin("plugin.jpa") version "2.3.21"
    id("org.springframework.boot") version "4.1.3"
}

group = "com.esd"
version = "0.0.1-SNAPSHOT"

// Hibernate는 지연 로딩을 위해 엔티티를 상속한 프록시를 만든다. Kotlin 클래스는 기본이 final이라 열어 준다.
allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // Spring의 null 관련 애너테이션을 Kotlin 타입 검사에 엄격하게 반영한다.
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // 의존성 버전은 Spring Boot BOM이 정한다. 아래에는 버전을 적지 않는다.
    implementation(platform(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES))

    // HTTP 서버(Spring MVC + 내장 Tomcat)
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    // 인증(누가 불렀는가)과 권한(이 경로를 써도 되는가). 내부 토큰을 확인하는 필터를 여기에 건다.
    implementation("org.springframework.boot:spring-boot-starter-security")
    // 기동 여부를 확인할 /actuator/health
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // 지표를 Prometheus 형식으로 /actuator/prometheus에 낸다.
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    // Spring이 Kotlin 클래스의 생성자·null 가능성을 읽는 데 필요하다.
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // 요청 JSON을 Kotlin 클래스로 읽는 데 필요하다.
    implementation("tools.jackson.module:jackson-module-kotlin")

    // order를 HTTP로 호출한다(RestClient).
    implementation("org.springframework.boot:spring-boot-starter-restclient")

    // 결제 결과를 Kafka에 발행한다(libs/outbox의 KafkaOutboxPublisher).
    implementation("org.springframework.boot:spring-boot-starter-kafka")

    // DB 접근(Spring Data JPA + Hibernate)
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    // 테이블은 Flyway 마이그레이션으로 만든다.
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    runtimeOnly("org.flywaydb:flyway-database-postgresql")
    runtimeOnly("org.postgresql:postgresql")
    // outbox와 relay. 저장소의 libs/outbox를 composite build로 참조한다(settings.gradle.kts). 버전은 적지 않는다.
    implementation("esd:outbox")
    // 게이트웨이가 서명한 내부 토큰(JWT, HS256)을 확인한다. Spring Boot BOM 밖이라 버전을 직접 적는다.
    // Spring Security 7.1.3(oauth2-jose)이 쓰는 버전과 맞췄다.
    implementation("com.nimbusds:nimbus-jose-jwt:10.9.1")

    // 요청마다 traceId를 만든다. 오류 응답과 로그를 이 값으로 잇는다. 트레이스를 밖으로 내보내는 exporter는 넣지 않는다.
    implementation("org.springframework.boot:spring-boot-micrometer-tracing-brave")
    implementation("io.micrometer:micrometer-tracing-bridge-brave")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    // 테스트에서 PostgreSQL을 Docker 컨테이너로 띄운다.
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    // 테스트에서 Kafka를 Docker 없이 띄운다(embedded broker).
    testImplementation("org.springframework.kafka:spring-kafka-test")
    // 레이어 참조 규칙 검사. Spring Boot BOM 밖이라 버전을 직접 적는다.
    testImplementation("com.tngtech.archunit:archunit:1.4.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
    // 테스트 클래스마다 몇 개가 돌았는지 로그에 남긴다. CI 로그만 보고 DB 테스트가 실제로 돌았는지 알 수 있다.
    addTestListener(object : TestListener {
        override fun beforeSuite(suite: TestDescriptor) {}
        override fun beforeTest(testDescriptor: TestDescriptor) {}
        override fun afterTest(testDescriptor: TestDescriptor, result: TestResult) {}
        override fun afterSuite(suite: TestDescriptor, result: TestResult) {
            if (suite.className != null) {
                logger.lifecycle(
                    "${suite.className}: ${result.testCount}개 중 성공 ${result.successfulTestCount}, " +
                        "실패 ${result.failedTestCount}, 건너뜀 ${result.skippedTestCount}",
                )
            }
        }
    })
}

// Docker가 없는 곳에서 돌리는 테스트. DB가 필요한 테스트(@Tag("db"))만 뺀다. CI는 test로 전부 돌린다.
tasks.register<Test>("unitTest") {
    description = "DB가 필요 없는 테스트만 실행한다."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        excludeTags("db")
    }
}
