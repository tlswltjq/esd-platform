package com.esd.studio.api

import com.esd.studio.application.CreateProject
import com.esd.studio.application.GetMyProject
import com.esd.studio.application.GetReleaseRequest
import com.esd.studio.application.ListMyProjects
import com.esd.studio.application.RegisterBuild
import com.esd.studio.application.RequestRelease
import com.esd.studio.application.RequestReview
import com.esd.studio.application.UpdateStorePage
import com.esd.studio.domain.BuildInput
import com.esd.studio.domain.StorePageInput
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

// Presentation 레이어. 요청을 받아 Business에 넘기고 응답을 만든다. 기능 하나에 Business 클래스 하나가 대응한다.
// 누가 부를 수 있는지는 여기에 적지 않는다. SecurityConfiguration에 경로별로 모여 있다(창작자만).
// @AuthenticationPrincipal은 Security가 내부 토큰에서 확인해 둔 "요청한 계정"을 받는다. 소유자 확인에 그 계정 id를 쓴다.
@RestController
class ProjectController(
    private val createProject: CreateProject,
    private val listMyProjects: ListMyProjects,
    private val getMyProject: GetMyProject,
    private val updateStorePage: UpdateStorePage,
    private val registerBuild: RegisterBuild,
    private val requestReview: RequestReview,
    private val requestRelease: RequestRelease,
    private val getReleaseRequest: GetReleaseRequest,
) {
    @PostMapping("/projects")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@AuthenticationPrincipal creator: AccountCaller, @RequestBody request: CreateProjectRequest): ProjectResponse =
        ProjectResponse.from(createProject.execute(creator.accountId, request.productCode, request.title))

    @GetMapping("/projects")
    fun list(
        @AuthenticationPrincipal creator: AccountCaller,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): ProjectListResponse = ProjectListResponse.from(listMyProjects.execute(creator.accountId, page, size))

    @GetMapping("/projects/{projectId}")
    fun get(@AuthenticationPrincipal creator: AccountCaller, @PathVariable projectId: String): ProjectResponse =
        ProjectResponse.from(getMyProject.execute(creator.accountId, projectId))

    @PutMapping("/projects/{projectId}/store-page")
    fun updateStorePage(
        @AuthenticationPrincipal creator: AccountCaller,
        @PathVariable projectId: String,
        @RequestBody request: UpdateStorePageRequest,
    ): ProjectResponse {
        val input = StorePageInput(
            title = request.title,
            shortDescription = request.shortDescription,
            thumbnailUrl = request.thumbnailUrl,
            videoUrl = request.videoUrl,
            content = request.content,
            price = request.price,
            genres = request.genres,
        )
        return ProjectResponse.from(updateStorePage.execute(creator.accountId, projectId, request.contentVersion, input))
    }

    // 빌드를 더하면 프로젝트의 버전이 오른다. 새 버전을 알 수 있게 프로젝트를 돌려준다.
    @PostMapping("/projects/{projectId}/builds")
    @ResponseStatus(HttpStatus.CREATED)
    fun registerBuild(
        @AuthenticationPrincipal creator: AccountCaller,
        @PathVariable projectId: String,
        @RequestBody request: RegisterBuildRequest,
    ): ProjectResponse {
        val input = BuildInput(request.version, request.fileName, request.fileSize, request.checksum)
        return ProjectResponse.from(registerBuild.execute(creator.accountId, projectId, input))
    }

    // 새로 만들었으면 201, 같은 내용으로 이미 요청해 둔 것을 돌려줬으면 200이다.
    @PostMapping("/projects/{projectId}/review-requests")
    fun requestReview(
        @AuthenticationPrincipal creator: AccountCaller,
        @PathVariable projectId: String,
        @RequestBody request: RequestReviewRequest,
    ): ResponseEntity<ReviewRequestResponse> {
        val requested = requestReview.execute(creator.accountId, projectId, request.contentVersion)
        val status = if (requested.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(ReviewRequestResponse.from(requested.reviewRequest))
    }

    // 새로 만들었으면 201, 이 버전의 출시 요청이 이미 있어 그것을 돌려줬으면 200이다.
    // 새 요청의 status는 항상 REQUESTED다. 전달 결과는 아래의 출시 요청 조회로 확인한다.
    @PostMapping("/projects/{projectId}/release-requests")
    fun requestRelease(
        @AuthenticationPrincipal creator: AccountCaller,
        @PathVariable projectId: String,
        @RequestBody request: RequestReleaseRequest,
    ): ResponseEntity<ReleaseRequestResponse> {
        val requested = requestRelease.execute(creator.accountId, projectId, request.contentVersion)
        val status = if (requested.created) HttpStatus.CREATED else HttpStatus.OK
        return ResponseEntity.status(status).body(ReleaseRequestResponse.from(requested.releaseRequest))
    }

    // 출시 요청 하나. REQUESTED로 답을 받은 창작자가 결과를 확인한다.
    @GetMapping("/projects/{projectId}/release-requests/{releaseRequestId}")
    fun getReleaseRequest(
        @AuthenticationPrincipal creator: AccountCaller,
        @PathVariable projectId: String,
        @PathVariable releaseRequestId: String,
    ): ReleaseRequestResponse = ReleaseRequestResponse.from(getReleaseRequest.execute(creator.accountId, projectId, releaseRequestId))
}
