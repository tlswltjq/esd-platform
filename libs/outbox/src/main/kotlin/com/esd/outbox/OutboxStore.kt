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
            insert into outbox (id, type, message_key, payload, created_at, attempts, next_attempt_at)
            values (:id, :type, :key, :payload, :now, 0, :now)
            """,
        )
            .param("id", id).param("type", type).param("key", key).param("payload", payload).param("now", utc(now))
            .update()
        instantDeliverer()?.deliverAfterCommit(key)
        return id
    }

    // 아래 둘은 "전달할 수 있는 행 하나"를 잠그고 읽는다.
    //   전달할 수 있는 행: 아직 발행하지 못했고, 같은 key에 더 먼저 넣은 끝나지 않은 행이 없다(순서 보장).
    // 두 걸음으로 한다. 먼저 후보의 id를 잠금 없이 읽고, 그 id의 행을 하나씩 잠가 본다(for update skip locked).
    // 다른 relay가 잠근 행은 건너뛰고 다음 후보로 간다. 인스턴스가 여럿이어도 같은 행을 두 번 집지 않는다.
    //
    // 한 문장(조건으로 찾으면서 for update)으로 하지 않는 이유는 MySQL의 잠금 범위다(#503).
    // REPEATABLE READ에서 잠금 조회는 찾는 동안 읽은 행을 모두, 그 사이 간격(gap)까지 트랜잭션 끝까지 잠근다.
    // 조건으로 찾으면 이미 발행한 행들이나 발행을 기다리는 행 전체가 잠기고, 그 간격에 들어오는 insert가 발행이 끝날 때까지 기다린다.
    // id(primary key)로 한 행을 잠그면 그 행 하나만 잠긴다.
    //
    // 후보는 잠그기 전에 읽은 것이라 그 사이 다른 쪽이 발행했거나, 발행에 실패해 다음 시도 시각을 미뤘을 수 있다.
    // 그래서 잠글 때 아직 발행 전인지, (relay라면) 시도할 시각이 그대로 지났는지 다시 본다.
    // 후보의 앞선 행은 발행이 끝난 것이고 되돌아가지 않으므로 순서 조건은 다시 보지 않는다.
    //
    // 후보는 한 번에 CANDIDATES개씩 읽는다. 읽은 후보를 하나도 잠그지 못했으면(모두 다른 relay가 잡고 있다) 그 뒤의 후보를 이어서 읽는다.
    // 잠글 수 있는 행이 뒤에 남아 있는데 앞의 몇 개가 잠겼다는 이유로 "없다"고 답하지 않는다.

    // 시도할 시각이 된 행 가운데 가장 먼저 넣은 것. relay가 쓴다.
    fun lockNextDue(now: Instant): OutboxMessage? {
        var afterSeq = 0L
        while (true) {
            val candidates = dueCandidates(now, afterSeq)
            if (candidates.isEmpty()) {
                return null
            }
            candidates.firstNotNullOfOrNull { lockPending(it.id, dueBy = now) }?.let { return it }
            afterSeq = candidates.last().seq
        }
    }

    // 시도할 시각이 된 행의 id를 afterSeq 뒤부터 넣은 순서로 읽는다. 잠그지 않는다.
    private fun dueCandidates(now: Instant, afterSeq: Long): List<Candidate> = jdbcClient.sql(
        """
        select o.id, o.seq from outbox o
        where o.published_at is null and o.next_attempt_at <= :now and o.seq > :afterSeq
          and not exists (
              select 1 from outbox p
              where p.message_key = o.message_key and p.seq < o.seq and p.published_at is null
          )
        order by o.seq
        limit $CANDIDATES
        """,
    ).param("now", utc(now)).param("afterSeq", afterSeq).query { rs, _ -> Candidate(rs.getString("id"), rs.getLong("seq")) }.list()

    private data class Candidate(val id: String, val seq: Long)

    // 그 key의 행 가운데 가장 먼저 넣은 것. 시도할 시각을 기다리지 않는다. commit 직후 바로 전달할 때 쓴다.
    // 다른 곳에서 그 행을 잡고 있으면(전달 중) 건너뛰고 null이다.
    fun lockNextOfKey(key: String): OutboxMessage? = jdbcClient.sql(
        """
        select o.id from outbox o
        where o.message_key = :key and o.published_at is null
        order by o.seq
        limit 1
        """,
    ).param("key", key).query(String::class.java).list().filterNotNull().firstNotNullOfOrNull { lockPending(it, dueBy = null) }

    // 그 id의 행이 아직 발행 전이면 잠그고 읽는다. 발행됐거나 다른 곳에서 잠갔으면 null이다.
    // dueBy를 주면 다음 시도 시각이 그 시각까지 지난 행만 잡는다. 후보로 읽은 뒤 다른 relay가 발행에 실패해 시각을 미룬 행은 null이다.
    // 잠금 조회라 조건은 snapshot이 아니라 지금 값으로 본다.
    private fun lockPending(id: String, dueBy: Instant?): OutboxMessage? {
        val due = if (dueBy == null) "" else " and next_attempt_at <= :dueBy"
        val query = jdbcClient.sql("select * from outbox where id = :id and published_at is null$due for update skip locked").param("id", id)
        return (if (dueBy == null) query else query.param("dueBy", utc(dueBy))).query(::toMessage).optional().orElse(null)
    }

    // 그 key의 모든 행을 넣은 순서대로 읽는다. 잠그지 않는다. 상태를 확인할 때 쓴다.
    fun findByKey(key: String): List<OutboxMessage> =
        jdbcClient.sql("select * from outbox where message_key = :key order by seq").param("key", key).query(::toMessage).list()

    // 아래 둘은 시도 한 번의 결과를 적는다. 시도 횟수를 하나 올린다.

    fun markPublished(id: String, now: Instant) {
        jdbcClient.sql("update outbox set attempts = attempts + 1, published_at = :now where id = :id")
            .param("id", id).param("now", utc(now)).update()
    }

    fun postpone(id: String, nextAttemptAt: Instant) {
        jdbcClient.sql("update outbox set attempts = attempts + 1, next_attempt_at = :next where id = :id")
            .param("id", id).param("next", utc(nextAttemptAt)).update()
    }

    // JDBC driver는 Instant를 바로 받지 않는다. PostgreSQL(timestamptz)과 MySQL(datetime) 모두 OffsetDateTime은 받는다.
    private fun utc(instant: Instant): OffsetDateTime = instant.atOffset(ZoneOffset.UTC)

    private fun instant(rs: ResultSet, column: String): Instant? = rs.getObject(column, OffsetDateTime::class.java)?.toInstant()

    @Suppress("UNUSED_PARAMETER")
    private fun toMessage(rs: ResultSet, rowNum: Int): OutboxMessage = OutboxMessage(
        id = rs.getString("id"),
        type = rs.getString("type"),
        key = rs.getString("message_key"),
        payload = rs.getString("payload"),
        createdAt = instant(rs, "created_at")!!,
        attempts = rs.getInt("attempts"),
        nextAttemptAt = instant(rs, "next_attempt_at")!!,
        publishedAt = instant(rs, "published_at"),
    )

    private companion object {
        // 한 번에 읽는 후보의 수. 앞의 후보를 다른 relay가 잡고 있으면 다음 후보를 잠가 본다.
        const val CANDIDATES = 10
    }
}
