// 서비스들이 함께 쓰는 outbox library의 독립 빌드다.
// 서비스는 자기 settings.gradle.kts에서 includeBuild("../libs/outbox")로 이 빌드를 불러오고(composite build),
// build.gradle.kts에서 implementation("esd:outbox") 좌표로 참조한다. 저장소에 올리거나 내려받지 않는다.
plugins {
    // 로컬에 JDK 21이 없으면 내려받는다. 없으면 jvmToolchain(21)이 실패한다.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "outbox"
