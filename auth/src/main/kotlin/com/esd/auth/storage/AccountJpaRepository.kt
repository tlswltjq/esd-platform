package com.esd.auth.storage

import java.time.Instant
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

interface AccountJpaRepository : JpaRepository<AccountEntity, String> {
    fun existsByLoginId(loginId: String): Boolean

    fun existsByTypeAndEmail(type: String, email: String): Boolean

    fun findByLoginId(loginId: String): AccountEntity?

    // 그 로그인 아이디의 계정이 없으면 넣는다. 있으면 아무것도 하지 않는다. 넣은 행의 수(1 또는 0)를 돌려준다.
    // "있는지 보고 넣는다"를 DB의 한 문장으로 한다. 같은 아이디의 insert가 동시에 와도 하나만 들어가고 나머지는 0을 받는다.
    // on conflict는 PostgreSQL의 문법이다. login_id의 충돌만 넘어간다. 타입과 이메일이 겹치면 전처럼 유일 제약 위반이다.
    @Modifying
    @Query(
        value = """
            insert into account (id, login_id, type, email, password_hash, created_at)
            values (:id, :loginId, :type, :email, :passwordHash, :createdAt)
            on conflict (login_id) do nothing
        """,
        nativeQuery = true,
    )
    fun insertIfLoginIdAbsent(
        @Param("id") id: String,
        @Param("loginId") loginId: String,
        @Param("type") type: String,
        @Param("email") email: String,
        @Param("passwordHash") passwordHash: String,
        @Param("createdAt") createdAt: Instant,
    ): Int
}
