package com.esd.outbox

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

// table outbox를 읽고 쓴다. table은 서비스의 migration이 만든다(컬럼은 README "outbox library").
// JPA를 쓰지 않는다. 서비스의 entity scan 범위와 얽히지 않게 SQL로만 한다.
// 모든 메서드는 호출한 쪽이 연 transaction 안에서 실행된다.
class OutboxStore(
    private val jdbcClient: JdbcClient,
    // commit 직후의 즉시 전달을 맡는 쪽. OutboxInstantDeliverer가 이 class를 거쳐 행을 읽으므로 늦게 찾는다. 없으면 즉시 전달을 하지 않는다.
    private val instantDeliverer: () -> OutboxInstantDeliverer? = { null },
) {
    // 전달할 것을 넣는다. 업무 변경과 같은 transaction에서 호출한다. 그래야 함께 저장되거나 함께 사라진다.
    // 그 transaction이 commit되면 library가 그 key를 한 번 바로 전달해 본다(OutboxInstantDeliverer). 서비스는 따로 전달하지 않는다.
    // 넣은 행의 id를 돌려준다.
    fun append(type: String, key: String, payload: String, now: Instant): String {
        val id = "obx_" + UUID.randomUUID().toString().replace("-", "")
        jdbcClient.sql(
            """
            insert into outbox (id, type, key, payload, created_at, attempts, next_attempt_at)
            values (:id, :type, :key, :payload, :now, 0, :now)
            """,
        )
            .param("id", id).param("type", type).param("key", key).param("payload", payload).param("now", utc(now))
            .update()
        instantDeliverer()?.deliverAfterCommit(key)
        return id
    }

    // 아래 조회 둘은 "전달할 수 있는 행 하나"를 잠그고 읽는다.
    //   끝나지 않은 행이고(성공도 거절도 아니다), 같은 key에 더 먼저 넣은 끝나지 않은 행이 없다(순서 보장).
    //   for update skip locked: 다른 relay가 잠근 행은 건너뛴다. 인스턴스가 여럿이어도 같은 행을 두 번 집지 않는다.

    // 시도할 시각이 된 행 가운데 가장 먼저 넣은 것. relay가 쓴다.
    fun lockNextDue(now: Instant): OutboxMessage? = jdbcClient.sql(
        """
        select o.* from outbox o
        where o.published_at is null and o.failed_at is null and o.next_attempt_at <= :now
          and not exists (
              select 1 from outbox p
              where p.key = o.key and p.seq < o.seq and p.published_at is null and p.failed_at is null
          )
        order by o.seq
        limit 1
        for update of o skip locked
        """,
    ).param("now", utc(now)).query(::toMessage).optional().orElse(null)

    // 그 key의 행 가운데 가장 먼저 넣은 것. 시도할 시각을 기다리지 않는다. commit 직후 바로 전달할 때 쓴다.
    // 다른 곳에서 그 행을 잡고 있으면(전달 중) 건너뛰고 null이다.
    fun lockNextOfKey(key: String): OutboxMessage? = lockNextOfKey(key, "for update of o skip locked")

    // lockNextOfKey와 같되, 다른 곳에서 그 행을 잡고 있으면 그 transaction이 끝날 때까지 기다린다.
    // 기다린 뒤 그 행이 이미 끝났으면(전달됐거나 거절됐으면) null이다. 아직 남아 있으면 잠그고 돌려준다.
    // 기다리던 행이 끝났는데 그 key에 다음 행이 남아 있으면 다시 찾는다(기다린 뒤에는 처음 고른 행만 다시 확인하기 때문이다).
    fun lockNextOfKeyWaiting(key: String): OutboxMessage? {
        repeat(WAITING_RETRIES) {
            val message = lockNextOfKey(key, "for update of o")
            if (message != null || countPendingOfKey(key) == 0L) {
                return message
            }
        }
        return null
    }

    private fun lockNextOfKey(key: String, lock: String): OutboxMessage? = jdbcClient.sql(
        """
        select o.* from outbox o
        where o.key = :key and o.published_at is null and o.failed_at is null
          and not exists (
              select 1 from outbox p
              where p.key = o.key and p.seq < o.seq and p.published_at is null and p.failed_at is null
          )
        order by o.seq
        limit 1
        $lock
        """,
    ).param("key", key).query(::toMessage).optional().orElse(null)

    // 그 key에 아직 끝나지 않은 행의 수.
    fun countPendingOfKey(key: String): Long = jdbcClient.sql(
        "select count(*) from outbox where key = :key and published_at is null and failed_at is null",
    ).param("key", key).query(Long::class.java).single()

    // 그 key의 모든 행을 넣은 순서대로 읽는다. 잠그지 않는다. 상태를 확인할 때 쓴다.
    fun findByKey(key: String): List<OutboxMessage> =
        jdbcClient.sql("select * from outbox where key = :key order by seq").param("key", key).query(::toMessage).list()

    // 아래 셋은 시도 한 번의 결과를 적는다. 시도 횟수를 하나 올린다.

    fun markPublished(id: String, now: Instant) {
        jdbcClient.sql("update outbox set attempts = attempts + 1, published_at = :now where id = :id")
            .param("id", id).param("now", utc(now)).update()
    }

    fun markFailed(id: String, status: Int, now: Instant) {
        jdbcClient.sql("update outbox set attempts = attempts + 1, failed_at = :now, failed_status = :status where id = :id")
            .param("id", id).param("status", status).param("now", utc(now)).update()
    }

    fun postpone(id: String, nextAttemptAt: Instant) {
        jdbcClient.sql("update outbox set attempts = attempts + 1, next_attempt_at = :next where id = :id")
            .param("id", id).param("next", utc(nextAttemptAt)).update()
    }

    // PostgreSQL JDBC driver는 Instant를 바로 받지 않는다. timestamptz에는 OffsetDateTime을 쓴다.
    private fun utc(instant: Instant): OffsetDateTime = instant.atOffset(ZoneOffset.UTC)

    private fun instant(rs: ResultSet, column: String): Instant? = rs.getObject(column, OffsetDateTime::class.java)?.toInstant()

    @Suppress("UNUSED_PARAMETER")
    private fun toMessage(rs: ResultSet, rowNum: Int): OutboxMessage = OutboxMessage(
        id = rs.getString("id"),
        type = rs.getString("type"),
        key = rs.getString("key"),
        payload = rs.getString("payload"),
        createdAt = instant(rs, "created_at")!!,
        attempts = rs.getInt("attempts"),
        nextAttemptAt = instant(rs, "next_attempt_at")!!,
        publishedAt = instant(rs, "published_at"),
        failedAt = instant(rs, "failed_at"),
        failedStatus = rs.getObject("failed_status") as Int?,
    )

    private companion object {
        // 기다린 뒤 다음 행을 다시 찾는 횟수.
        const val WAITING_RETRIES = 3
    }
}
