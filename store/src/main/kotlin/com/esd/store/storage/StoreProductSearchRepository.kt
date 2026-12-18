package com.esd.store.storage

import java.time.Instant
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository

// Data Access 레이어. 상품 사본의 검색 쿼리다. 조건(제목, 장르 수)에 따라 where 절이 달라져 SQL을 직접 조립한다.
// 조립하는 것은 고정 문자열뿐이고, 입력값은 모두 바인딩 파라미터로 넘긴다.
// 목록에 쓰는 컬럼만 읽어 본문(큰 text)을 가져오지 않는다.
@Repository
class StoreProductSearchRepository(
    private val jdbcClient: JdbcClient,
) {
    // 정렬. 마지막 키는 모두 상품 코드라 순서가 결정적이다.
    enum class OrderBy(val sql: String) {
        FIRST_RELEASED_DESC("first_released_at desc, product_code"),
        PRICE_ASC("price asc, product_code"),
        PRICE_DESC("price desc, product_code"),
    }

    fun count(keyword: String?, genreCodes: List<String>): Long {
        val condition = Condition(keyword, genreCodes)
        return jdbcClient.sql("select count(*) from store_product ${condition.where}")
            .params(condition.params)
            .query(Long::class.java)
            .single()
    }

    fun find(keyword: String?, genreCodes: List<String>, orderBy: OrderBy, limit: Int, offset: Long): List<StoreProductSummaryRow> {
        val condition = Condition(keyword, genreCodes)
        val sql = """
            select product_code, title, short_description, thumbnail_url, price, currency, genres, first_released_at
            from store_product ${condition.where}
            order by ${orderBy.sql}
            limit :limit offset :offset
        """
        return jdbcClient.sql(sql)
            .params(condition.params)
            .param("limit", limit)
            .param("offset", offset)
            .query { rs, _ ->
                StoreProductSummaryRow(
                    productCode = rs.getString("product_code"),
                    title = rs.getString("title"),
                    shortDescription = rs.getString("short_description"),
                    thumbnailUrl = rs.getString("thumbnail_url"),
                    price = rs.getLong("price"),
                    currency = rs.getString("currency"),
                    genres = rs.getString("genres"),
                    firstReleasedAt = rs.getTimestamp("first_released_at").toInstant(),
                )
            }
            .list()
    }

    // where 절과 그 파라미터.
    private class Condition(keyword: String?, genreCodes: List<String>) {
        val params: MutableMap<String, Any> = mutableMapOf()
        val where: String

        init {
            val clauses = mutableListOf<String>()
            if (keyword != null) {
                // 대소문자를 가리지 않는 부분 일치. LIKE의 특수 문자(%, _, !)는 문자 그대로 찾도록 이스케이프한다.
                clauses.add("lower(title) like :keyword escape '!'")
                params["keyword"] = "%" + keyword.lowercase().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%"
            }
            // 장르마다 조건 하나다(AND). genres 컬럼은 코드를 쉼표로 이은 값이라 앞뒤에 쉼표를 붙여 코드 단위로 맞춘다.
            genreCodes.forEachIndexed { index, code ->
                clauses.add("(',' || genres || ',') like :genre$index")
                params["genre$index"] = "%,$code,%"
            }
            where = if (clauses.isEmpty()) "" else "where " + clauses.joinToString(" and ")
        }
    }
}

class StoreProductSummaryRow(
    val productCode: String,
    val title: String,
    val shortDescription: String,
    val thumbnailUrl: String?,
    val price: Long,
    val currency: String,
    val genres: String,
    val firstReleasedAt: Instant,
)
