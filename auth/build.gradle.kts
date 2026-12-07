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

    // HTTP 서버(Spring MVC + 내장 Tomcat)
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    // 기동 여부를 확인할 /actuator/health
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    // Spring이 Kotlin 클래스의 생성자·null 가능성을 읽는 데 필요하다.
    implementation("org.jetbrains.kotlin:kotlin-reflect")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
