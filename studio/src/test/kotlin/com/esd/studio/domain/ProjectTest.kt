package com.esd.studio.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

// DB도 Spring도 쓰지 않는다.
class ProjectTest {
    private val owner = AccountId("usr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
    private val other = AccountId("usr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
    private val created = Project.create("my-game", "내 게임", owner)
    private val fullPage = StorePage(
        title = "내 게임",
        shortDescription = "짧은 소개",
        thumbnailUrl = "https://cdn.example.com/thumb.png",
        videoUrl = null,
        content = "본문",
        price = 12000,
        genres = listOf(Genre.ACTION),
    )

    @Test
    @DisplayName("새 프로젝트는 버전 1이고 제목만 채워져 있다")
    fun startsAtVersionOne() {
        assertEquals(1, created.contentVersion)
        assertEquals("내 게임", created.storePage.title)
        assertEquals("", created.storePage.content)
        assertEquals(0, created.storePage.price)
        assertEquals(null, created.currentBuildId)
        assertTrue(created.id.value.matches(Regex("^prj_[0-9a-f]{32}$")))
    }

    @Test
    @DisplayName("소유자만 자기 것으로 본다")
    fun knowsItsOwner() {
        assertTrue(created.isOwnedBy(owner))
        assertFalse(created.isOwnedBy(other))
    }

    @Test
    @DisplayName("스토어 페이지를 바꾸면 버전이 1 오른다")
    fun bumpsVersionOnChange() {
        val updated = created.withStorePage(fullPage)

        assertEquals(2, updated.contentVersion)
        assertEquals(fullPage, updated.storePage)
        // 원래 값은 바뀌지 않는다.
        assertEquals(1, created.contentVersion)
    }

    @Test
    @DisplayName("같은 내용으로 바꾸면 버전이 오르지 않는다")
    fun keepsVersionWhenNothingChanged() {
        val updated = created.withStorePage(fullPage)

        assertSame(updated, updated.withStorePage(fullPage.copy()))
    }

    @Test
    @DisplayName("빌드를 올리면 현재 빌드가 바뀌고 버전이 1 오른다")
    fun bumpsVersionOnNewBuild() {
        val buildId = BuildId.generate()

        val updated = created.withCurrentBuild(buildId)

        assertEquals(buildId, updated.currentBuildId)
        assertEquals(2, updated.contentVersion)
    }

    @Test
    @DisplayName("제목, 소개, 본문, 썸네일, 장르, 빌드가 모두 있어야 심사를 요청할 수 있다")
    fun readyOnlyWhenEverythingIsFilled() {
        val ready = created.withStorePage(fullPage).withCurrentBuild(BuildId.generate())
        assertTrue(ready.isReadyForReview())

        val incomplete = mapOf(
            "빌드 없음" to created.withStorePage(fullPage),
            "소개 없음" to ready.withStorePage(fullPage.copy(shortDescription = " ")),
            "본문 없음" to ready.withStorePage(fullPage.copy(content = "")),
            "썸네일 없음" to ready.withStorePage(fullPage.copy(thumbnailUrl = null)),
            "장르 없음" to ready.withStorePage(fullPage.copy(genres = emptyList())),
        )
        incomplete.forEach { (name, project) -> assertFalse(project.isReadyForReview(), name) }
    }

    @Test
    @DisplayName("영상 주소와 가격은 심사 요청의 조건이 아니다")
    fun videoAndPriceAreOptional() {
        val ready = created.withStorePage(fullPage.copy(videoUrl = null, price = 0)).withCurrentBuild(BuildId.generate())

        assertTrue(ready.isReadyForReview())
    }
}
