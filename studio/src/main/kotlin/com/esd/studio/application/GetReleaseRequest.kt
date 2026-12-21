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
    // 읽기 여러 번을 read-only 트랜잭션 하나(DB 연결 하나)로 묶는다. 같은 시점을 보장하지는 않는다.
    // 격리 수준이 READ COMMITTED라 문장마다 그때 커밋된 값을 읽는다. 그 사이 값이 바뀌면 한 응답에 다른 시점의 값이 섞일 수 있고, 다시 조회하면 맞는다.
    @Transactional(readOnly = true)
    fun execute(creatorId: AccountId, rawProjectId: String, rawReleaseRequestId: String): ReleaseRequest {
        val project = projectReader.getOwned(rawProjectId, creatorId)
        return releaseRequestReader.getOf(project.id, rawReleaseRequestId)
    }
}
