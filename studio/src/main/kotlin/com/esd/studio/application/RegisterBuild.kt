package com.esd.studio.application

import com.esd.studio.domain.AccountId
import com.esd.studio.domain.BuildAppender
import com.esd.studio.domain.BuildReader
import com.esd.studio.domain.DuplicateBuildVersionException
import com.esd.studio.domain.BuildInput
import com.esd.studio.domain.BuildInputValidator
import com.esd.studio.domain.ProjectDetail
import com.esd.studio.domain.ProjectDetailReader
import com.esd.studio.domain.ProjectReader
import com.esd.studio.domain.ProjectUpdater
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

// Business 레이어. 빌드의 기록을 더하고 그것을 프로젝트의 현재 빌드로 삼는다.
// 파일 자체는 아직 받지 않는다(이슈 #308).
@Service
class RegisterBuild(
    private val buildInputValidator: BuildInputValidator,
    private val projectReader: ProjectReader,
    private val buildReader: BuildReader,
    private val buildAppender: BuildAppender,
    private val projectUpdater: ProjectUpdater,
    private val projectDetailReader: ProjectDetailReader,
) {
    // 프로젝트를 잠그고 "버전 중복 확인, 빌드 저장, 현재 빌드 바꾸기"를 한 트랜잭션으로 묶는다.
    @Transactional
    fun execute(creatorId: AccountId, rawProjectId: String, input: BuildInput): ProjectDetail {
        val newBuild = buildInputValidator.validate(input)

        val project = projectReader.getOwnedForUpdate(rawProjectId, creatorId)
        if (buildReader.existsByVersion(project.id, newBuild.version)) {
            throw DuplicateBuildVersionException()
        }

        val build = buildAppender.append(project.id, newBuild)
        val updated = project.withCurrentBuild(build.id)
        projectUpdater.update(updated)
        return projectDetailReader.read(updated)
    }
}
