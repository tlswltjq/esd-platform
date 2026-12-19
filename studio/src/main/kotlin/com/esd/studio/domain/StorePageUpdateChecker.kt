package com.esd.studio.domain

import org.springframework.stereotype.Component

// Implement 레이어. 스토어 페이지를 고쳐도 되는지 확인한다.
@Component
class StorePageUpdateChecker {
    // 요청이 본 버전이 지금 버전과 다르면 그 사이에 내용이 바뀐 것이다. 덮어쓰지 않고 거절한다.
    //   요청이 본 버전이 지금 버전과 다르다 -> StaleContentVersionException
    fun check(project: Project, contentVersion: Long) {
        if (project.contentVersion != contentVersion) {
            throw StaleContentVersionException()
        }
    }
}
