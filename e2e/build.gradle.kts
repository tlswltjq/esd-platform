plugins {
    // Kotlin 버전은 서비스와 맞춘다.
    kotlin("jvm") version "2.3.21"
}

group = "com.esd"
version = "0.0.1-SNAPSHOT"

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
}

dependencies {
    // 의존성 버전은 서비스와 같은 Spring Boot BOM이 정한다. 아래에는 버전을 적지 않는다.
    testImplementation(platform("org.springframework.boot:spring-boot-dependencies:4.1.3"))

    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    // 응답과 메시지의 JSON을 읽는다.
    testImplementation("tools.jackson.core:jackson-databind")
    // DB를 Docker 컨테이너로 띄운다. order는 MySQL, payment는 아직 PostgreSQL이다(#492).
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("org.testcontainers:testcontainers-mysql")
    // 결과를 확인하고 실패했을 때 양쪽 상태를 출력하려고 DB를 직접 읽는다.
    testImplementation("org.postgresql:postgresql")
    testImplementation("com.mysql:mysql-connector-j")
    // Kafka를 Docker 없이 띄운다(embedded broker). 서비스의 테스트와 같은 방식이다.
    testImplementation("org.springframework.kafka:spring-kafka-test")
    // gateway 대신 내부 토큰을 서명한다. 서비스와 같은 버전이다.
    testImplementation("com.nimbusds:nimbus-jose-jwt:10.9.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.slf4j:slf4j-simple")
}

tasks.withType<Test> {
    useJUnitPlatform()
    // 띄울 서비스의 실행 jar를 먼저 만든다.
    dependsOn(gradle.includedBuild("payment").task(":bootJar"))
    dependsOn(gradle.includedBuild("order").task(":bootJar"))
    systemProperty("e2e.payment.jar", file("../payment/build/libs/payment-0.0.1-SNAPSHOT.jar").absolutePath)
    systemProperty("e2e.order.jar", file("../order/build/libs/order-0.0.1-SNAPSHOT.jar").absolutePath)
    // 서비스의 로그를 남길 곳. 실패하면 여기서 본다.
    systemProperty("e2e.log.dir", layout.buildDirectory.dir("service-logs").get().asFile.absolutePath)
    // 서비스가 바뀌면 다시 돌아야 한다. jar를 입력으로 둔다.
    inputs.files("../payment/build/libs/payment-0.0.1-SNAPSHOT.jar", "../order/build/libs/order-0.0.1-SNAPSHOT.jar")
    testLogging {
        // 실패했을 때 출력한 양쪽 상태를 CI 로그에서 볼 수 있게 한다.
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
