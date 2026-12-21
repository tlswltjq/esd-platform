package com.esd.studio.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

// DB도 Spring도 쓰지 않는다.
class InputValidatorsTest {
    private val projectInputValidator = ProjectInputValidator()
    private val pageValidator = PageValidator()
    private val storePageValidator = StorePageValidator()
    private val buildInputValidator = BuildInputValidator()

    private val page = StorePageInput(
        title = "내 게임",
        shortDescription = "짧은 소개",
        thumbnailUrl = "https://cdn.example.com/thumb.png",
        videoUrl = "https://video.example.com/watch?v=1",
        content = "본문",
        price = 12000,
        genres = listOf("RPG", "ACTION"),
    )
    private val build = BuildInput("1.0.0", "game.zip", 1024, "a".repeat(64))

    @Test
    @DisplayName("상품 코드는 영문, 숫자로 시작하고 영문, 숫자, 점, 밑줄, 하이픈으로 1~50자다")
    fun productCode() {
        listOf("a", "My-Game_1.0", "0game", "a".repeat(50)).forEach { code ->
            assertEquals(code, projectInputValidator.validateProductCode(code))
        }
        listOf("", "-game", ".game", "my game", "게임", "a".repeat(51), "game\n", " game").forEach { code ->
            assertViolation(InputViolation.INVALID_PRODUCT_CODE, "코드: '$code'") { projectInputValidator.validateProductCode(code) }
        }
    }

    @Test
    @DisplayName("목록의 page는 0~10000, size는 1~100이다")
    fun pageQuery() {
        assertEquals(PageQuery(0, 1), pageValidator.validate(0, 1))
        assertEquals(PageQuery(10000, 100), pageValidator.validate(10000, 100))
        listOf(-1 to 20, 10001 to 20, 0 to 0, 0 to 101, 0 to -1).forEach { (page, size) ->
            assertViolation(InputViolation.INVALID_PAGE, "page=$page size=$size") { pageValidator.validate(page, size) }
        }
    }

    @Test
    @DisplayName("스토어 페이지: 제목은 앞뒤 공백을 떼고, 장르는 코드 순으로 정렬한다")
    fun normalizesStorePage() {
        val validated = storePageValidator.validate(page.copy(title = "  내 게임  "))

        assertEquals("내 게임", validated.title)
        assertEquals(listOf(Genre.ACTION, Genre.RPG), validated.genres)
        assertEquals(12000, validated.price)
    }

    @Test
    @DisplayName("스토어 페이지: 소개, 본문, 주소, 장르는 비워 둘 수 있다. 빈 주소는 null이 된다")
    fun allowsDraft() {
        val validated = storePageValidator.validate(
            page.copy(shortDescription = "", content = "", thumbnailUrl = " ", videoUrl = null, genres = emptyList(), price = 0),
        )

        assertEquals(null, validated.thumbnailUrl)
        assertEquals(null, validated.videoUrl)
        assertEquals(emptyList<Genre>(), validated.genres)
    }

    @Test
    @DisplayName("스토어 페이지: 길이 상한까지는 받고, 넘으면 거절한다")
    fun lengthLimits() {
        storePageValidator.validate(page.copy(title = "a".repeat(200), shortDescription = "a".repeat(500), content = "a".repeat(100_000)))

        assertViolation(InputViolation.INVALID_TITLE) { storePageValidator.validate(page.copy(title = "a".repeat(201))) }
        assertViolation(InputViolation.INVALID_TITLE) { storePageValidator.validate(page.copy(title = "   ")) }
        assertViolation(InputViolation.INVALID_TITLE) { storePageValidator.validate(page.copy(title = "a\u0000b")) }
        assertViolation(InputViolation.INVALID_SHORT_DESCRIPTION) { storePageValidator.validate(page.copy(shortDescription = "a".repeat(501))) }
        assertViolation(InputViolation.INVALID_CONTENT) { storePageValidator.validate(page.copy(content = "a".repeat(100_001))) }
        assertViolation(InputViolation.INVALID_PRICE) { storePageValidator.validate(page.copy(price = -1)) }
    }

    @Test
    @DisplayName("스토어 페이지: 주소는 http, https만 받는다")
    fun urls() {
        listOf(
            "ftp://example.com/a.png",
            "javascript:alert(1)",
            "/relative/path.png",
            "example.com/a.png",
            "https://user:pw@example.com/a.png",
            "https://",
            "https://example.com/a b.png",
            "https://example.com/" + "a".repeat(1000),
        ).forEach { url ->
            assertViolation(InputViolation.INVALID_URL, "썸네일: $url") { storePageValidator.validate(page.copy(thumbnailUrl = url)) }
            assertViolation(InputViolation.INVALID_URL, "영상: $url") { storePageValidator.validate(page.copy(videoUrl = url)) }
        }
        assertEquals("HTTP://example.com/a.png", storePageValidator.validate(page.copy(thumbnailUrl = "HTTP://example.com/a.png")).thumbnailUrl)
    }

    @Test
    @DisplayName("스토어 페이지: 장르는 알려진 코드로 중복 없이 최대 3개다")
    fun genres() {
        assertEquals(3, storePageValidator.validate(page.copy(genres = listOf("RPG", "ACTION", "PUZZLE"))).genres.size)
        listOf(
            listOf("UNKNOWN"),
            listOf("action"),
            listOf("ACTION", "ACTION"),
            listOf("ACTION", "RPG", "PUZZLE", "RACING"),
            listOf(""),
        ).forEach { genres ->
            assertViolation(InputViolation.INVALID_GENRES, "장르: $genres") { storePageValidator.validate(page.copy(genres = genres)) }
        }
    }

    @Test
    @DisplayName("빌드: 버전의 공백을 떼고, 파일 이름은 경로의 마지막 조각만 남기고, 체크섬은 소문자로 바꾼다")
    fun normalizesBuild() {
        val validated = buildInputValidator.validate(
            BuildInput(" 1.0.0 ", "C:\\builds\\win/game.zip", 1, "ABCDEF" + "0".repeat(58)),
        )

        assertEquals(NewBuild("1.0.0", "game.zip", 1, "abcdef" + "0".repeat(58)), validated)
    }

    @Test
    @DisplayName("빌드: 버전, 파일 이름, 크기, 체크섬 중 하나라도 틀리면 거절한다")
    fun rejectsInvalidBuild() {
        listOf(
            build.copy(version = " "),
            build.copy(version = "v".repeat(101)),
            build.copy(fileName = ""),
            build.copy(fileName = "dir/"),
            build.copy(fileName = "f".repeat(256)),
            build.copy(fileSize = 0),
            build.copy(fileSize = -1),
            build.copy(checksum = "a".repeat(63)),
            build.copy(checksum = "g".repeat(64)),
            build.copy(checksum = ""),
        ).forEach { input ->
            assertViolation(InputViolation.INVALID_BUILD, "입력: $input") { buildInputValidator.validate(input) }
        }
    }

    private fun assertViolation(expected: InputViolation, message: String = "", block: () -> Unit) {
        val thrown = assertThrows(InvalidInputException::class.java, { block() }, message)
        assertEquals(expected, thrown.violation, message)
    }
}
