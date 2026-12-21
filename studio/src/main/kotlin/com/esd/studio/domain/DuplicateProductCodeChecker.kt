package com.esd.studio.domain

import com.esd.studio.storage.ProjectRepository
import org.springframework.stereotype.Component

// Implement 레이어. 상품 코드가 이미 쓰이고 있는지 확인한다(duplicate = 중복, check = 확인하다).
@Component
class DuplicateProductCodeChecker(
    private val projectRepository: ProjectRepository,
) {
    // 그 상품 코드의 프로젝트가 이미 있으면 DuplicateProductCodeException이다.
    fun check(productCode: String) {
        if (projectRepository.existsByProductCode(productCode)) {
            throw DuplicateProductCodeException()
        }
    }
}
