package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.ProjectInputValidator
import com.esd.studio.domain.ProjectPage
import com.esd.studio.domain.ProjectReader
import org.springframework.stereotype.Service

// Business 레이어. 내 프로젝트를 최근에 만든 순으로 한 쪽씩 읽는다.
// 읽기 한 번이라 트랜잭션을 열지 않는다.
@Service
class ListMyProjects(
    private val projectInputValidator: ProjectInputValidator,
    private val projectReader: ProjectReader,
) {
    fun execute(creatorId: AccountId, page: Int, size: Int): ProjectPage {
        val query = projectInputValidator.validatePage(page, size)
        return projectReader.findPageByOwner(creatorId, query)
    }
}
