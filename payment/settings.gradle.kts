// payment 서비스의 독립 빌드. 다른 서비스 폴더의 코드를 참조하지 않는다(결정 0-3).
// 업무를 모르는 기술 코드만 libs/의 library로 함께 쓴다(README "공유 library").
plugins {
    // 로컬에 JDK 21이 없으면 내려받는다. 없으면 jvmToolchain(21)이 실패한다.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "payment"

// outbox library의 빌드를 불러온다(composite build). build.gradle.kts의 "esd:outbox"가 이 빌드로 바뀐다.
includeBuild("../libs/outbox")
