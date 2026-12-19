package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.ReleaseRequest
import com.esd.studio.domain.ReleaseRequestReader
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 내 프로젝트의 출시 요청 하나를 읽는다. 창작자가 출시의 상태(REQUESTED, COMPLETED, FAILED)를 확인한다.
@Service
class GetReleaseRequest(
    private val projectReader: ProjectReader,
    private val releaseRequestReader: ReleaseRequestReader,
) {
    // 소유 확인과 조회를 같은 시점의 값으로 읽으려고 묶는다.
    @Transactional(readOnly = true)
    fun execute(creatorId: AccountId, rawProjectId: String, rawReleaseRequestId: String): ReleaseRequest {
        val project = projectReader.getOwned(rawProjectId, creatorId)
        return releaseRequestReader.getOf(project.id, rawReleaseRequestId)
    }
}
