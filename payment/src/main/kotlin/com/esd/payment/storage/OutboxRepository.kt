package com.esd.payment.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

// 아래 조회 셋은 모두 "전달할 수 있는 행 하나"를 잠그고 읽는다.
//   끝나지 않은 행이고(성공도 거절도 아니다), 같은 key에 더 먼저 넣은 끝나지 않은 행이 없다(순서 보장).
//   for update skip locked: 다른 relay가 잠근 행은 건너뛴다. 인스턴스가 여럿이어도 같은 행을 두 번 집지 않는다.
interface OutboxRepository : JpaRepository<OutboxEntity, String> {
    @Modifying
    @Query(
        value = """
            insert into outbox (id, type, key, payload, created_at, attempts, next_attempt_at)
            values (:id, :type, :key, :payload, :now, 0, :now)
        """,
        nativeQuery = true,
    )
    fun insert(
        @Param("id") id: String,
        @Param("type") type: String,
        @Param("key") key: String,
        @Param("payload") payload: String,
        @Param("now") now: Instant,
    ): Int

    // 시도할 시각이 된 행 가운데 가장 먼저 넣은 것. relay가 쓴다.
    @Query(
        value = """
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
        nativeQuery = true,
    )
    fun lockNextDue(@Param("now") now: Instant): OutboxEntity?

    // 그 key의 행 가운데 가장 먼저 넣은 것. 시도할 시각을 기다리지 않는다. 요청 처리 중에 바로 전달할 때 쓴다.
    @Query(
        value = """
            select o.* from outbox o
            where o.key = :key and o.published_at is null and o.failed_at is null
              and not exists (
                  select 1 from outbox p
                  where p.key = o.key and p.seq < o.seq and p.published_at is null and p.failed_at is null
              )
            order by o.seq
            limit 1
            for update of o skip locked
        """,
        nativeQuery = true,
    )
    fun lockNextOfKey(@Param("key") key: String): OutboxEntity?

    @Query(
        value = "select count(*) from outbox o where o.key = :key and o.published_at is null and o.failed_at is null",
        nativeQuery = true,
    )
    fun countPendingOfKey(@Param("key") key: String): Long
}
