package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.ProjectDetail
import com.esd.studio.domain.ProjectDetailReader
import com.esd.studio.domain.ProjectReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 내 프로젝트 하나를 읽는다. 남의 프로젝트는 읽지 못한다.
@Service
class GetMyProject(
    private val projectReader: ProjectReader,
    private val projectDetailReader: ProjectDetailReader,
) {
    // 프로젝트, 빌드, 심사 요청을 같은 시점의 값으로 읽으려고 묶는다.
    @Transactional(readOnly = true)
    fun execute(creatorId: AccountId, rawProjectId: String): ProjectDetail {
        val project = projectReader.getOwned(rawProjectId, creatorId)
        return projectDetailReader.read(project)
    }
}
