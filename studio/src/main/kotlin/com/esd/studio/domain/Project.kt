package com.esd.studio.domain

// 창작자가 만드는 프로젝트(게임). 바꾸지 않는 값이다. 바뀐 결과는 새 값으로 돌려준다.
data class Project(
    val id: ProjectId,
    // 사람이 읽는 코드. 전체에서 유일하고 바뀌지 않는다.
    val productCode: String,
    val ownerId: AccountId,
    val storePage: StorePage,
    // 가장 최근에 등록한 빌드. 아직 없으면 null이다.
    val currentBuildId: BuildId?,
    // 내용이 바뀔 때마다 1씩 오른다. 수정과 심사 요청은 "내가 본 버전"을 함께 보내고, 다르면 거절당한다.
    val contentVersion: Long,
) {
    fun isOwnedBy(accountId: AccountId): Boolean = ownerId == accountId

    // 내용이 같으면 버전을 올리지 않는다. 같은 요청을 다시 보내도 버전이 헛돌지 않는다.
    fun withStorePage(page: StorePage): Project =
        if (page == storePage) this else copy(storePage = page, contentVersion = contentVersion + 1)

    // 새 빌드를 올리면 그 빌드가 현재 빌드가 된다. 심사 대상이 달라지므로 버전이 오른다.
    fun withCurrentBuild(buildId: BuildId): Project =
        copy(currentBuildId = buildId, contentVersion = contentVersion + 1)

    // 심사를 요청하려면 제목, 소개, 본문, 썸네일, 빌드, 장르 하나 이상이 채워져 있어야 한다.
    fun isReadyForReview(): Boolean =
        storePage.title.isNotBlank() &&
            storePage.shortDescription.isNotBlank() &&
            storePage.content.isNotBlank() &&
            !storePage.thumbnailUrl.isNullOrBlank() &&
            storePage.genres.isNotEmpty() &&
            currentBuildId != null

    companion object {
        const val INITIAL_CONTENT_VERSION = 1L

        // 새 프로젝트는 코드와 제목만 가지고 시작한다. 나머지는 비어 있다.
        fun create(productCode: String, title: String, ownerId: AccountId): Project = Project(
            id = ProjectId.generate(),
            productCode = productCode,
            ownerId = ownerId,
            storePage = StorePage(
                title = title,
                shortDescription = "",
                thumbnailUrl = null,
                videoUrl = null,
                content = "",
                price = 0,
                genres = emptyList(),
            ),
            currentBuildId = null,
            contentVersion = INITIAL_CONTENT_VERSION,
        )
    }
}
