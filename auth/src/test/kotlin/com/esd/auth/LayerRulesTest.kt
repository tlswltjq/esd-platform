package com.esd.auth

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.properties.CanBeAnnotated.Predicates.annotatedWith
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service

// README "코드 규칙"의 레이어 참조 규칙을 검사한다.
// 레이어는 이렇게 가린다.
//   Presentation = api 패키지
//   Business     = domain 패키지의 @Service 클래스
//   Implement    = domain 패키지의 @Component 클래스
//   Data Access  = storage 패키지
// domain 패키지의 나머지(값, 예외)는 레이어 사이를 오가는 타입이라 Presentation과 Business가 함께 쓴다.
class LayerRulesTest {
    private val classes: JavaClasses = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("com.esd.auth")

    @Test
    @DisplayName("Presentation은 Data Access를 참조하지 않는다 (건너뛰기 금지)")
    fun presentationDoesNotUseDataAccess() {
        noClasses().that().resideInAPackage(API)
            .should().dependOnClassesThat().resideInAPackage(STORAGE)
            .check(classes)
    }

    @Test
    @DisplayName("Presentation은 Implement를 참조하지 않는다 (건너뛰기 금지)")
    fun presentationDoesNotUseImplement() {
        noClasses().that().resideInAPackage(API)
            .should().dependOnClassesThat(IMPLEMENT)
            .check(classes)
    }

    @Test
    @DisplayName("Business는 Data Access를 참조하지 않는다 (건너뛰기 금지)")
    fun businessDoesNotUseDataAccess() {
        noClasses().that(BUSINESS)
            .should().dependOnClassesThat().resideInAPackage(STORAGE)
            .check(classes)
    }

    @Test
    @DisplayName("Business는 다른 Business를 참조하지 않는다 (같은 레이어 참조 금지)")
    fun businessDoesNotUseOtherBusiness() {
        noClasses().that(BUSINESS)
            .should().dependOnClassesThat(BUSINESS)
            .check(classes)
    }

    @Test
    @DisplayName("domain은 Presentation을 참조하지 않는다 (역방향 금지)")
    fun domainDoesNotUsePresentation() {
        noClasses().that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAPackage(API)
            .check(classes)
    }

    @Test
    @DisplayName("Implement는 Business를 참조하지 않는다 (역방향 금지)")
    fun implementDoesNotUseBusiness() {
        noClasses().that(IMPLEMENT)
            .should().dependOnClassesThat(BUSINESS)
            .check(classes)
    }

    @Test
    @DisplayName("Data Access는 위 레이어를 참조하지 않는다 (역방향 금지)")
    fun dataAccessDoesNotUseUpperLayers() {
        noClasses().that().resideInAPackage(STORAGE)
            .should().dependOnClassesThat().resideInAnyPackage(API, DOMAIN)
            .check(classes)
    }

    companion object {
        private const val API = "com.esd.auth.api.."
        private const val DOMAIN = "com.esd.auth.domain.."
        private const val STORAGE = "com.esd.auth.storage.."

        private val BUSINESS: DescribedPredicate<JavaClass> =
            resideInAPackage(DOMAIN).and(annotatedWith(Service::class.java)).`as`("Business(domain의 @Service)")
        private val IMPLEMENT: DescribedPredicate<JavaClass> =
            resideInAPackage(DOMAIN).and(annotatedWith(Component::class.java)).`as`("Implement(domain의 @Component)")
    }
}
