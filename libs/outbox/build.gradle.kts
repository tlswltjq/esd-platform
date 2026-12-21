plugins {
    // 버전은 이 library를 쓰는 서비스와 맞춘다.
    kotlin("jvm") version "2.3.21"
    `java-library`
}

// 서비스가 참조하는 좌표는 "esd:outbox"다(group + settings.gradle.kts의 rootProject.name).
group = "esd"
version = "0.0.1-SNAPSHOT"

kotlin {
    jvmToolchain(21)
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // 의존성 버전은 Spring Boot BOM이 정한다. 서비스와 같은 버전을 쓴다.
    implementation(platform("org.springframework.boot:spring-boot-dependencies:4.1.3"))

    // JdbcClient와 TransactionTemplate. 공개 class의 생성자에 드러나서 api로 둔다.
    api("org.springframework:spring-jdbc")
    api("org.springframework:spring-tx")
    // 자동 설정(@AutoConfiguration, @ConditionalOnProperty)과 scheduler(@Scheduled).
    implementation("org.springframework.boot:spring-boot-autoconfigure")
    implementation("org.springframework:spring-context")
    implementation("org.slf4j:slf4j-api")
    // Kafka 발행(KafkaOutboxPublisher). Kafka로 발행하는 서비스만 spring-kafka를 의존성에 더한다. 그래서 compileOnly다.
    compileOnly("org.springframework.kafka:spring-kafka")
    // 지표(OutboxMetrics). 서비스가 actuator를 쓰면 Micrometer가 있다. 없는 서비스에서는 지표를 등록하지 않는다.
    compileOnly("io.micrometer:micrometer-core")

    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:4.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.mockito:mockito-core")
    testImplementation("org.springframework.kafka:spring-kafka")
    // Docker 없이 도는 embedded broker.
    testImplementation("org.springframework.kafka:spring-kafka-test")
    testImplementation("io.micrometer:micrometer-core")
    testImplementation("com.tngtech.archunit:archunit:1.4.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
