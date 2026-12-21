package com.esd.e2e

import java.sql.DriverManager

// 서비스의 DB를 직접 읽는다. API로 볼 수 없는 것(원장의 줄 수, outbox)을 확인하고, 실패했을 때 상태를 출력하는 데 쓴다.
class Db(private val url: String, private val username: String, private val password: String) {
    fun query(sql: String, vararg args: Any?): List<Map<String, Any?>> =
        DriverManager.getConnection(url, username, password).use { connection ->
            connection.prepareStatement(sql).use { statement ->
                args.forEachIndexed { index, arg -> statement.setObject(index + 1, arg) }
                statement.executeQuery().use { rows ->
                    val columns = (1..rows.metaData.columnCount).map { rows.metaData.getColumnLabel(it) }
                    buildList {
                        while (rows.next()) {
                            add(columns.associateWith { rows.getObject(it) })
                        }
                    }
                }
            }
        }

    fun update(sql: String, vararg args: Any?): Int =
        DriverManager.getConnection(url, username, password).use { connection ->
            connection.prepareStatement(sql).use { statement ->
                args.forEachIndexed { index, arg -> statement.setObject(index + 1, arg) }
                statement.executeUpdate()
            }
        }

    fun count(sql: String, vararg args: Any?): Long = query(sql, *args).single().values.single() as Long
}
