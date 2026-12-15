package com.esd.studio.domain

import org.springframework.stereotype.Component

// Implement 레이어. 빌드 기록의 입력을 검증한다.
// 파일을 받지 않으므로 크기와 체크섬은 창작자가 적은 값이다. 실제 파일과 맞는지는 아직 확인하지 못한다(이슈 #308).
@Component
class BuildInputValidator {
    fun validate(input: BuildInput): NewBuild {
        val version = input.version.trim()
        // 경로가 붙어 오면 마지막 조각만 남긴다.
        val fileName = input.fileName.replace('\\', '/').substringAfterLast('/').trim()
        val checksum = input.checksum.trim().lowercase()

        val valid = version.length in 1..MAX_VERSION_LENGTH &&
            fileName.length in 1..MAX_FILE_NAME_LENGTH &&
            !version.contains('\u0000') &&
            !fileName.contains('\u0000') &&
            input.fileSize > 0 &&
            CHECKSUM_PATTERN.matches(checksum)
        if (!valid) {
            throw InvalidInputException(InputViolation.INVALID_BUILD)
        }
        return NewBuild(version, fileName, input.fileSize, checksum)
    }

    companion object {
        const val MAX_VERSION_LENGTH = 100
        const val MAX_FILE_NAME_LENGTH = 255

        // SHA-256의 16진수 64자.
        private val CHECKSUM_PATTERN = Regex("^[0-9a-f]{64}$")
    }
}
