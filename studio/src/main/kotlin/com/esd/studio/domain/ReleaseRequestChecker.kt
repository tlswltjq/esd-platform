package com.esd.studio.domain

import org.springframework.stereotype.Component

// Implement 레이어. 출시를 요청할 수 있는지 확인한다(check = 확인하다).
// 프로젝트 행을 잠근 트랜잭션 안에서 호출한다. 그래야 확인한 뒤 저장할 때까지 상태가 바뀌지 않는다.
@Component
class ReleaseRequestChecker(
    private val releaseRequestReader: ReleaseRequestReader,
    private val reviewRequestReader: ReviewRequestReader,
) {
    // 이 버전에 이미 있는 출시 요청(REQUESTED, COMPLETED)을 찾는다. 있으면 새로 만들지 않고 그것을 돌려주면 된다.
    // 없거나 FAILED만 있으면 null이다. catalog가 거절한 버전은 같은 버전으로 다시 출시를 요청할 수 있다.
    //   요청이 본 버전이 지금 버전과 다르다 -> StaleContentVersionException
    fun findSameRequest(project: Project, contentVersion: Long): ReleaseRequest? {
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }
        return releaseRequestReader.findActive(project.id, project.contentVersion)
    }

    // 지금 버전을 승인한 심사 요청과 그 스냅샷을 돌려준다. 승인되지 않았으면 NotApprovedException이다.
    fun getApprovedReview(project: Project): ApprovedReview =
        reviewRequestReader.findApproved(project.id, project.contentVersion) ?: throw NotApprovedException()
}
