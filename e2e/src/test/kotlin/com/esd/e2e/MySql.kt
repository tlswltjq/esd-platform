package com.esd.e2e

import org.testcontainers.mysql.MySQLContainer
import java.sql.DriverManager

// 테스트용 MySQL을 Docker 컨테이너로 하나 띄운다. 서비스마다 database를 하나씩 만들어 쓴다.
// database를 만들 수 있게 root로 접속한다.
object MySql {
    private val container: MySQLContainer by lazy {
        MySQLContainer("mysql:8.4").withUsername("root").withPassword("e2e").also { it.start() }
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
