package com.weave.project.controller;

import com.weave.global.auth.CurrentMember;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.BaselineCreateRequest;
import com.weave.project.dto.BaselineCreateResponse;
import com.weave.project.dto.BaselineDetailResponse;
import com.weave.project.dto.BaselineDocumentRoleRequest;
import com.weave.project.dto.BaselineDocumentsAddRequest;
import com.weave.project.dto.BaselineSummaryResponse;
import com.weave.project.dto.CurrentBaselineResponse;
import com.weave.project.dto.ReanalysisTargetResponse;
import com.weave.project.service.BaselineService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * A. 기준선 (A-15 ~ A-19) + 화면 동작(현재 버전에 적용·판단 역할 변경·문서 빼기 = 새 기준선, 기준 종료)
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/baselines")
@RequiredArgsConstructor
public class BaselineController {

    private final BaselineService baselineService;
    private final com.weave.project.service.BaselineRecommendationService recommendationService;

    /** 기준선 AI 추천 — 지금 기준선을 출발점으로 사용중·추가·교체·제외·넣지 않은 후보. 저장하지 않는다 (PM) */
    @PostMapping("/recommendation")
    public com.weave.project.dto.BaselineRecommendationDtos.RecommendationResponse recommend(@PathVariable UUID projectId,
            @RequestBody(required = false) com.weave.project.dto.BaselineRecommendationDtos.RecommendRequest body, CurrentMember member) {
        return recommendationService.recommend(projectId, member, body == null ? java.util.Set.of() : body.documentIdSet());
    }

    /** A-18 새 기준선 생성 — "새로운 기준 생성" / "기준 수정하기"(기준 문서 재선택, #N → #N+1) */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BaselineCreateResponse create(@PathVariable UUID projectId, CurrentMember member,
                                         @Valid @RequestBody BaselineCreateRequest request) {
        return baselineService.create(projectId, member, request);
    }

    /** A-15 현재 기준선과 포함·미포함 문서 */
    @GetMapping("/current")
    public CurrentBaselineResponse getCurrent(@PathVariable UUID projectId, CurrentMember member) {
        return baselineService.getCurrent(projectId, member);
    }

    /** A-16 기준선 이력 */
    @GetMapping
    public PageResponse<BaselineSummaryResponse> list(@PathVariable UUID projectId, CurrentMember member,
                                                      @RequestParam(defaultValue = "0") int page,
                                                      @RequestParam(defaultValue = "20") int size) {
        return baselineService.list(projectId, member, page, size);
    }

    /** A-17 기준선 상세 */
    @GetMapping("/{baselineId}")
    public BaselineDetailResponse get(@PathVariable UUID projectId, @PathVariable UUID baselineId,
                                      CurrentMember member) {
        return baselineService.get(projectId, baselineId, member);
    }

    /** A-19 재분석 대상 CR 건수 — 기준선을 바꾸기 전 확인 창 */
    @GetMapping("/{baselineId}/reanalysis-targets")
    public ReanalysisTargetResponse reanalysisTargets(@PathVariable UUID projectId, @PathVariable UUID baselineId,
                                                      CurrentMember member) {
        return baselineService.countReanalysisTargets(projectId, baselineId, member);
    }

    /** "현재 버전에 적용" / "등록된 문서 불러오기 → 선택 문서 추가" — 현재 문서 + 추가 문서로 새 기준선(#N+1) */
    @PostMapping("/{baselineId}/documents")
    @ResponseStatus(HttpStatus.CREATED)
    public BaselineCreateResponse addDocuments(@PathVariable UUID projectId, @PathVariable UUID baselineId,
                                               CurrentMember member,
                                               @Valid @RequestBody BaselineDocumentsAddRequest request) {
        return baselineService.addDocuments(projectId, baselineId, member, request.documents(),
                request.baselineEffectiveDate(), request.changeReason(), request.confirms());
    }

    /** "판단 역할 변경" (기준 적용 ↔ 참고) — 새 기준선(#N+1) */
    @PatchMapping("/{baselineId}/documents/{documentVersionId}")
    public BaselineCreateResponse changeDocumentRole(@PathVariable UUID projectId, @PathVariable UUID baselineId,
                                                     @PathVariable UUID documentVersionId, CurrentMember member,
                                                     @Valid @RequestBody BaselineDocumentRoleRequest request) {
        return baselineService.changeDocumentRole(projectId, baselineId, documentVersionId, member,
                request.judgmentRole(), request.changeReason(), request.confirms());
    }

    /** "문서 삭제" — 그 문서를 뺀 새 기준선(#N+1). 문서·버전은 남는다 */
    @DeleteMapping("/{baselineId}/documents/{documentVersionId}")
    public BaselineCreateResponse removeDocument(@PathVariable UUID projectId, @PathVariable UUID baselineId,
                                                 @PathVariable UUID documentVersionId, CurrentMember member,
                                                 @RequestParam(required = false) String changeReason) {
        return baselineService.removeDocument(projectId, baselineId, documentVersionId, member, changeReason);
    }

    /** 기준선 휴지통 */
    @GetMapping("/trash")
    public java.util.List<com.weave.project.dto.BaselineSummaryResponse> trash(@PathVariable UUID projectId, CurrentMember member) {
        return baselineService.listTrash(projectId, member);
    }

    /** 기준선 삭제 (휴지통으로). 현재·최근·판단에 쓰인 기준선은 거절 */
    @DeleteMapping("/{baselineId}")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID projectId, @PathVariable UUID baselineId, CurrentMember member) {
        baselineService.delete(projectId, baselineId, member);
    }

    @PostMapping("/{baselineId}/restore")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void restore(@PathVariable UUID projectId, @PathVariable UUID baselineId, CurrentMember member) {
        baselineService.restore(projectId, baselineId, member);
    }

    @DeleteMapping("/{baselineId}/permanent")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void purge(@PathVariable UUID projectId, @PathVariable UUID baselineId, CurrentMember member) {
        baselineService.purge(projectId, baselineId, member);
    }

    /** "기준 종료/삭제" — 지우지 않고 ENDED로 바꾼다 */
    @PostMapping("/{baselineId}/end")
    public BaselineDetailResponse end(@PathVariable UUID projectId, @PathVariable UUID baselineId,
                                      CurrentMember member) {
        return baselineService.end(projectId, baselineId, member);
    }
}
