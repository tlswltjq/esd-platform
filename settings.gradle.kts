// 저장소를 통째로 열었을 때 IDE가 서비스들을 모듈로 알아보게 하는 묶음(composite build)이다.
// 서비스의 빌드를 하나로 합친 것이 아니다. 서비스마다 자기 settings.gradle.kts와 build.gradle.kts를 가진
// 독립 빌드 그대로이고, 여기서는 그 빌드들을 나란히 불러올 뿐이다(결정 0-3: 서비스는 다른 서비스의 코드를 참조하지 않는다).
// libs/는 서비스들이 함께 쓰는 library의 독립 빌드다. 쓰는 서비스가 자기 settings.gradle.kts에서 따로 불러온다.
// 그래서 여기에는 build.gradle.kts를 두지 않고, 공통 플러그인이나 의존성도 적지 않는다.
// CI와 평소 작업은 지금처럼 서비스 폴더에서 ./gradlew를 돌린다.
rootProject.name = "esd-platform"

includeBuild("auth")
includeBuild("gateway")
includeBuild("studio")
includeBuild("review")
includeBuild("catalog")
includeBuild("store")
includeBuild("order")
includeBuild("payment")
includeBuild("license")
includeBuild("libs/outbox")
