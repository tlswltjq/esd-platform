package com.esd.e2e

import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.DriverManager

// 테스트용 PostgreSQL을 Docker 컨테이너로 하나 띄운다. 서비스마다 database를 하나씩 만들어 쓴다.
object Postgres {
    private val container: PostgreSQLContainer by lazy {
        PostgreSQLContainer("postgres:18.7-alpine").also { it.start() }
    }

    val username: String get() = container.username
    val password: String get() = container.password

    // 그 이름의 database를 만들고 접속 주소를 돌려준다.
    fun createDatabase(name: String): String {
        DriverManager.getConnection(container.jdbcUrl, username, password).use { connection ->
            connection.createStatement().use { it.execute("create database $name") }
        }
        return container.jdbcUrl.replace("/${container.databaseName}", "/$name")
    }
}
