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

    // 유일 제약에 걸리지 않으면 넣는다. 걸리면 아무것도 하지 않는다. 넣은 행의 수(1 또는 0)를 돌려준다.
    // "있는지 보고 넣는다"를 DB의 한 문장으로 한다. 같은 계정의 insert가 동시에 와도 하나만 들어가고 나머지는 0을 받는다.
    // on conflict는 PostgreSQL의 문법이다. 충돌 대상을 적지 않아서 모든 유일 제약(id, login_id, type과 email)의 충돌을 넘어간다.
    // 대상을 login_id로만 적으면 안 된다. 같은 값의 insert 둘이 동시에 오면 늦은 쪽이 login_id가 아니라
    // (type, email)의 유일 제약에서 먼저 기다리다가 위반으로 끝나는 일이 있다(#465, 로컬 PostgreSQL에서 재현했다).
    // 어느 제약에 걸렸는지는 이 문장으로 알 수 없다. 0이면 호출한 쪽이 읽어서 가른다.
    @Modifying
    @Query(
        value = """
            insert into account (id, login_id, type, email, password_hash, created_at)
            values (:id, :loginId, :type, :email, :passwordHash, :createdAt)
            on conflict do nothing
        """,
        nativeQuery = true,
    )
    fun insertIfAbsent(
        @Param("id") id: String,
        @Param("loginId") loginId: String,
        @Param("type") type: String,
        @Param("email") email: String,
        @Param("passwordHash") passwordHash: String,
        @Param("createdAt") createdAt: Instant,
    ): Int
}
