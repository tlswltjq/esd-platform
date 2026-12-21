package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.ProjectChangeSaver
import com.esd.studio.domain.ProjectDetail
import com.esd.studio.domain.ProjectDetailReader
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.StorePageInput
import com.esd.studio.domain.StorePageUpdateChecker
import com.esd.studio.domain.StorePageValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 스토어 페이지의 내용을 통째로 바꾼다.
// 요청은 자기가 본 버전(contentVersion)을 함께 보낸다. 그 사이에 내용이 바뀌었으면 덮어쓰지 않고 거절한다.
@Service
class UpdateStorePage(
    private val storePageValidator: StorePageValidator,
    private val projectReader: ProjectReader,
    private val storePageUpdateChecker: StorePageUpdateChecker,
    private val projectChangeSaver: ProjectChangeSaver,
    private val projectDetailReader: ProjectDetailReader,
) {
    // 프로젝트를 잠그고 "버전 확인, 수정"을 한 트랜잭션으로 묶는다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, contentVersion: Long, input: StorePageInput): ProjectDetail {
        val storePage = storePageValidator.validate(input)

        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        storePageUpdateChecker.check(project, contentVersion)

        val updated = project.withStorePage(storePage)
        projectChangeSaver.saveIfChanged(updated)
        return projectDetailReader.read(updated)
    }
}
