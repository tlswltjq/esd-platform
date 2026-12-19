package com.esd.gateway

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

// README 코드 규칙의 시각 규칙을 검사한다.
class ClockRulesTest {
    private val classes = ClassFileImporter()
        .withImportOption(ImportOption.DoNotIncludeTests())
        .importPackages("com.esd.gateway")

    @Test
    @DisplayName("시각은 Clock bean으로만 얻는다 (인자 없는 now(), 시스템 시계 직접 사용 금지. ClockConfiguration만 예외)")
    fun timeComesFromClock() {
        val nowTypes = listOf(Instant::class.java, LocalDateTime::class.java, LocalDate::class.java, LocalTime::class.java, OffsetDateTime::class.java, ZonedDateTime::class.java)
        nowTypes.forEach { type ->
            noClasses().should().callMethod(type, "now").check(classes)
        }
        noClasses().should().callMethod(System::class.java, "currentTimeMillis").check(classes)
        noClasses().that().doNotHaveSimpleName("ClockConfiguration")
            .should().callMethod(Clock::class.java, "systemUTC")
            .orShould().callMethod(Clock::class.java, "systemDefaultZone")
            .check(classes)
    }
}
