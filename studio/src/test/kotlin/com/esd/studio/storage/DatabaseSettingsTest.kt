package com.esd.studio.storage

import com.esd.studio.MySqlTestConfiguration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient

// MySQL을 쓰면서 정한 것(#492)이 실제 DB에서 지켜지는지 본다.
// 문자열 비교는 byte 그대로, 시각은 UTC, 격리 수준은 MySQL의 기본값이다.
// 조건이 붙은 유일 제약 둘은 generated column(active)으로 건다.
@Tag("db")
@Import(MySqlTestConfiguration::class)
@SpringBootTest
class DatabaseSettingsTest(
    @param:Autowired private val projectJpaRepository: ProjectJpaRepository,
    @param:Autowired private val jdbcClient: JdbcClient,
) {
    @BeforeEach
    fun reset() {
        listOf("release_request", "review_request", "build", "project").forEach { jdbcClient.sql("delete from $it").update() }
    }

    @Test
    @DisplayName("대소문자만 다른 상품 코드는 다른 프로젝트다")
    fun stringsCompareByBytes() {
        project("prj_lower", "case-game")
        project("prj_upper", "CASE-GAME")

        assertTrue(projectJpaRepository.existsByProductCode("case-game"))
        assertTrue(projectJpaRepository.existsByProductCode("CASE-GAME"))
        assertFalse(projectJpaRepository.existsByProductCode("Case-Game"))
    }

    @Test
    @DisplayName("시각은 microsecond까지 UTC로 저장되고 같은 값으로 읽힌다")
    fun instantsAreStoredInUtc() {
        val createdAt = Instant.parse("2026-07-01T23:30:00.123456Z")
        project("prj_utc", "utc-game", createdAt)

        val stored = jdbcClient.sql("select cast(created_at as char) from project where id = 'prj_utc'").query(String::class.java).single()
        assertEquals("2026-07-01 23:30:00.123456", stored)
        assertEquals(createdAt, projectJpaRepository.findById("prj_utc").get().createdAt)
    }

    @Test
    @DisplayName("격리 수준은 REPEATABLE READ다")
    fun isolationIsRepeatableRead() {
        assertEquals("REPEATABLE-READ", jdbcClient.sql("select @@transaction_isolation").query(String::class.java).single())
    }

    @Test
    @DisplayName("프로젝트 하나에 진행 중인 심사 요청은 하나다. 끝난 요청은 여럿일 수 있고, 끝나면 다시 요청할 수 있다")
    fun onlyOneActiveReviewRequestPerProject() {
        project("prj_a", "game-a")
        project("prj_b", "game-b")
        build("bld_a", "prj_a")
        build("bld_b", "prj_b")

        reviewRequest("rvr_1", "prj_a", "bld_a", "REQUESTED")
        assertThrows(DuplicateKeyException::class.java) { reviewRequest("rvr_2", "prj_a", "bld_a", "REQUESTED") }
        // 다른 프로젝트는 상관없다.
        reviewRequest("rvr_3", "prj_b", "bld_b", "REQUESTED")

        // 끝나면(FAILED) 같은 프로젝트로 다시 요청할 수 있다. 끝난 요청은 몇 개든 남는다.
        jdbcClient.sql("update review_request set status = 'FAILED' where id = 'rvr_1'").update()
        reviewRequest("rvr_4", "prj_a", "bld_a", "REQUESTED")
        jdbcClient.sql("update review_request set status = 'FAILED' where id = 'rvr_4'").update()
        reviewRequest("rvr_5", "prj_a", "bld_a", "REQUESTED")

        // 끝난 요청을 다시 진행 중으로 되돌리는 것도 막힌다.
        assertThrows(DuplicateKeyException::class.java) {
            jdbcClient.sql("update review_request set status = 'REQUESTED' where id = 'rvr_1'").update()
        }
    }

    @Test
    @DisplayName("프로젝트의 버전 하나에 FAILED가 아닌 출시 요청은 하나다. FAILED는 여럿일 수 있다")
    fun onlyOneLiveReleaseRequestPerVersion() {
        project("prj_a", "game-a")
        build("bld_a", "prj_a")
        reviewRequest("rvr_1", "prj_a", "bld_a", "FAILED")

        releaseRequest("rel_1", "prj_a", 1, "REQUESTED")
        assertThrows(DuplicateKeyException::class.java) { releaseRequest("rel_2", "prj_a", 1, "REQUESTED") }
        // 다른 버전은 상관없다.
        releaseRequest("rel_3", "prj_a", 2, "REQUESTED")

        // catalog가 거절하면(FAILED) 같은 버전으로 다시 요청할 수 있다.
        jdbcClient.sql("update release_request set status = 'FAILED' where id = 'rel_1'").update()
        releaseRequest("rel_4", "prj_a", 1, "REQUESTED")
        jdbcClient.sql("update release_request set status = 'FAILED' where id = 'rel_4'").update()
        releaseRequest("rel_5", "prj_a", 1, "REQUESTED")

        // 완료된 버전은 다시 출시하지 못한다.
        jdbcClient.sql("update release_request set status = 'COMPLETED', released_at = created_at where id = 'rel_5'").update()
        assertThrows(DuplicateKeyException::class.java) { releaseRequest("rel_6", "prj_a", 1, "REQUESTED") }
    }

    private val at = Instant.parse("2026-12-01T00:00:00Z")

    private fun project(id: String, productCode: String, createdAt: Instant = at) {
        jdbcClient.sql(
            """
            insert into project (id, product_code, owner_id, title, short_description, content, price, genres, content_version, created_at, updated_at)
            values (:id, :productCode, 'usr_owner', 'title', '', '', 0, '', 1, :at, :at)
            """,
        ).param("id", id).param("productCode", productCode).param("at", java.sql.Timestamp.from(createdAt)).update()
    }

    private fun build(id: String, projectId: String) {
        jdbcClient.sql(
            """
            insert into build (id, project_id, version, file_name, file_size, checksum, created_at)
            values (:id, :projectId, '1.0.0', 'game.zip', 1, 'c', :at)
            """,
        ).param("id", id).param("projectId", projectId).param("at", java.sql.Timestamp.from(at)).update()
    }

    private fun reviewRequest(id: String, projectId: String, buildId: String, status: String) {
        jdbcClient.sql(
            """
            insert into review_request (id, project_id, content_version, build_id, snapshot, status, created_at)
            values (:id, :projectId, 1, :buildId, '{}', :status, :at)
            """,
        ).param("id", id).param("projectId", projectId).param("buildId", buildId).param("status", status)
            .param("at", java.sql.Timestamp.from(at)).update()
    }

    private fun releaseRequest(id: String, projectId: String, contentVersion: Long, status: String) {
        jdbcClient.sql(
            """
            insert into release_request (id, project_id, review_request_id, content_version, status, created_at)
            values (:id, :projectId, 'rvr_1', :contentVersion, :status, :at)
            """,
        ).param("id", id).param("projectId", projectId).param("contentVersion", contentVersion).param("status", status)
            .param("at", java.sql.Timestamp.from(at)).update()
    }
}
