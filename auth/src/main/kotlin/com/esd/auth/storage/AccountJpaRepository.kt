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
    // on duplicate key update는 MySQL의 문법이다. 유일 제약(id, login_id, type과 email) 가운데 어느 것이 겹쳐도 넘어간다.
    // 겹치면 이미 있는 행의 id를 그 값 그대로 다시 적는다. 바뀌는 것이 없어서 0을 돌려준다(driver 설정 useAffectedRows).
    // insert ignore는 쓰지 않는다. 겹침 말고도 길이 초과나 not null 위반까지 넘어가기 때문이다(#492).
    // 어느 제약에 걸렸는지는 이 문장으로 알 수 없다. 0이면 호출한 쪽이 읽어서 가른다.
    @Modifying
    @Query(
        value = """
            insert into account (id, login_id, type, email, password_hash, created_at)
            values (:id, :loginId, :type, :email, :passwordHash, :createdAt)
            on duplicate key update id = id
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
