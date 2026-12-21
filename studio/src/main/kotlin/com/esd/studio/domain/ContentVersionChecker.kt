package com.esd.studio.domain

import org.springframework.stereotype.Component

// Implement 레이어. 요청이 본 버전이 프로젝트의 지금 버전인지 확인한다(content version = 내용의 버전, check = 확인하다).
// 스토어 페이지 수정, 심사 요청, 출시 요청이 같은 규칙을 쓴다. 프로젝트 행을 잠근 트랜잭션 안에서 호출한다.
@Component
class ContentVersionChecker {
    // 요청이 본 버전이 지금 버전과 다르면 그 사이에 내용이 바뀐 것이다. 낡은 내용을 보고 한 요청이라 거절한다.
    //   요청이 본 버전이 지금 버전과 다르다 -> StaleContentVersionException
    fun check(project: Project, contentVersion: Long) {
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }
    }
}
