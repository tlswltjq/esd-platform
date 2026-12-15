package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.DuplicateProductCodeException
import com.esd.studio.domain.Project
import com.esd.studio.domain.ProjectAppender
import com.esd.studio.domain.ProjectDetail
import com.esd.studio.domain.ProjectDetailReader
import com.esd.studio.domain.ProjectInputValidator
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.StorePageValidator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 상품 코드와 제목으로 새 프로젝트를 만든다. 만든 계정이 소유자가 된다.
@Service
class CreateProject(
    private val projectInputValidator: ProjectInputValidator,
    private val storePageValidator: StorePageValidator,
    private val projectReader: ProjectReader,
    private val projectAppender: ProjectAppender,
    private val projectDetailReader: ProjectDetailReader,
) {
    // 중복 확인과 저장을 한 트랜잭션으로 묶는다.
    @Transactional
    fun execute(creatorId: AccountId, rawProductCode: String, rawTitle: String): ProjectDetail {
        val productCode = projectInputValidator.validateProductCode(rawProductCode)
        val title = storePageValidator.validateTitle(rawTitle)

        if (projectReader.existsByProductCode(productCode)) {
            throw DuplicateProductCodeException()
        }

        val project = projectAppender.append(Project.create(productCode, title, creatorId))
        return projectDetailReader.read(project)
    }
}
