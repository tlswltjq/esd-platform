plugins {
    // Kotlin 버전은 Spring Boot 4.1.3이 관리하는 버전(kotlin.version)과 맞춘다.
    kotlin("jvm") version "2.3.21"
    // Kotlin 클래스는 기본이 final이다. Spring이 프록시를 만들 수 있게 @Component 계열 클래스를 open으로 연다.
    kotlin("plugin.spring") version "2.3.21"
    id("org.springframework.boot") version "4.1.3"
}

group = "com.esd"
version = "0.0.1-SNAPSHOT"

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
    // Spring Cloud의 버전 묶음. Spring Boot BOM 밖이라 버전을 직접 적는다.
    // 2025.1 계열이 Boot 4.0과 4.1을 지원한다. 2026.0은 Boot 4.2 기준이다. Boot를 올릴 때 함께 맞춘다.
    implementation(platform("org.springframework.cloud:spring-cloud-dependencies:2025.1.5"))

    // 게이트웨이. 서블릿(Spring MVC) 위에서 도는 쪽을 쓴다(이슈 #9의 2번).
    implementation("org.springframework.cloud:spring-cloud-starter-gateway-server-webmvc")
    // 기동 여부를 확인할 /actuator/health
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Spring이 Kotlin 클래스의 생성자·null 가능성을 읽는 데 필요하다.
    implementation("org.jetbrains.kotlin:kotlin-reflect")
    // JSON을 Kotlin 클래스로 읽는 데 필요하다.
    implementation("tools.jackson.module:jackson-module-kotlin")

    // 뒤 서비스로 넘기는 내부 토큰(JWT, HS256)에 서명한다. Spring Boot BOM 밖이라 버전을 직접 적는다.
    // auth가 확인에 쓰는 버전과 같다.
    implementation("com.nimbusds:nimbus-jose-jwt:10.9.1")

    // 요청마다 traceId를 만들고 뒤 서비스에 전파한다. 트레이스를 밖으로 내보내는 exporter는 넣지 않는다.
    implementation("org.springframework.boot:spring-boot-micrometer-tracing-brave")
    implementation("io.micrometer:micrometer-tracing-bridge-brave")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("com.tngtech.archunit:archunit:1.4.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
    // 테스트 클래스마다 몇 개가 돌았는지 로그에 남긴다.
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
