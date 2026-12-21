// 서비스 둘 이상을 실제로 띄워 함께 검증하는 테스트의 독립 빌드다(e2e = end to end, 끝에서 끝까지).
// 서비스의 코드를 참조하지 않는다. 서비스의 실행 jar를 만들어 프로세스로 띄우고 HTTP와 Kafka로만 만난다.
plugins {
    // 로컬에 JDK 21이 없으면 내려받는다. 없으면 jvmToolchain(21)이 실패한다.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "e2e"

// 띄울 서비스의 빌드를 불러온다(composite build). 이 빌드의 test가 두 서비스의 bootJar를 먼저 만든다(build.gradle.kts).
includeBuild("../payment")
includeBuild("../order")
