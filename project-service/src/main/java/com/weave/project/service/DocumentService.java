package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.response.PageRequests;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.BaselineApplyRequest;
import com.weave.project.dto.DocumentCreateRequest;
import com.weave.project.dto.DocumentCreateResponse;
import com.weave.project.dto.DocumentNameCheckResponse;
import com.weave.project.dto.DocumentSummaryResponse;
import com.weave.project.dto.DocumentVersionCreateRequest;
import com.weave.project.dto.DocumentVersionResponse;
import com.weave.project.dto.DocumentVersionUpdateRequest;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentCategory;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.integration.ProjectIdentityGateway;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A. 문서·버전 (A-11 ~ A-14, A-34). 버전을 등록하면 색인 요청 이벤트를 발행한다.
 * 문서 코드는 등록할 때 프로젝트 안에서 유형별로 발급한다 (예: CTR-001).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final BaselineDocumentRepository baselineDocumentRepository;
    private final com.weave.project.repository.DocumentChunkRepository documentChunkRepository;
    private final com.weave.project.repository.FileObjectRepository fileObjectRepository;
    private final com.weave.global.storage.ObjectStorage objectStorage;
    private final FileObjectService fileObjectService;
    private final BaselineService baselineService;
    private final DocumentIngestRequester ingestRequester;
    private final ProjectAccessChecker accessChecker;
    private final ObjectProvider<ProjectIdentityGateway> projectIdentityGatewayProvider;
    private final com.weave.project.repository.DocumentVersionViewStore versionViewStore;

    /** NEW·새 버전 배지를 다는 기간 — 이 기간이 지나면 보지 않았어도 배지를 뗀다 */
    static final java.time.Duration BADGE_WINDOW = java.time.Duration.ofDays(7);

    /** A-12 문서 등록 — 첫 버전 (이 프로젝트의 PM) */
    @Transactional
    public DocumentCreateResponse create(UUID projectId, CurrentMember member, DocumentCreateRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        rejectImmediateBaselineApply(request.documentType(), request.baselineApply());
        FileObject file = request.documentType().isImpactOnly()
                ? fileObjectService.getImpactWorkbookFile(project, request.fileObjectId())
                : fileObjectService.getContractDocumentFile(project, request.fileObjectId());
        DocumentApprovalStatus targetApproval = approvalOrDraft(request.documentApprovalStatus());
        rejectDuplicateFile(project, file, request.documentType(), targetApproval, request.documentEffectiveDate());
        if (request.documentSubtype() != null && request.documentSubtype().documentType() != request.documentType()) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_SUBTYPE_MISMATCH);
        }
        Document document = documentRepository.save(Document.create(project, request.documentTitle().trim(),
                request.documentType(), request.documentSubtype(), issueDocumentCode(project, request.documentType()),
                member.companyMemberId()));
        DocumentVersion version = documentVersionRepository.save(DocumentVersion.create(document, file, 1,
                targetApproval, request.documentEffectiveDate(),
                request.versionNote(), member.companyMemberId()));
        return afterVersionCreated(version);
    }

    /** A-13 새 버전 등록 (이 프로젝트의 PM) */
    @Transactional
    public DocumentCreateResponse addVersion(UUID projectId, UUID documentId, CurrentMember member,
                                             DocumentVersionCreateRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Document document = getDocument(project, documentId);
        rejectImmediateBaselineApply(document.getDocumentType(), request.baselineApply());
        FileObject file = document.getDocumentType().isImpactOnly()
                ? fileObjectService.getImpactWorkbookFile(project, request.fileObjectId())
                : fileObjectService.getContractDocumentFile(project, request.fileObjectId());
        DocumentApprovalStatus targetApproval = approvalOrDraft(request.documentApprovalStatus());
        rejectDuplicateFile(project, file, document.getDocumentType(), targetApproval, request.documentEffectiveDate());
        int versionNo = documentVersionRepository.findMaxVersionNo(document) + 1;
        // 이름이 첫 파일 이름(…-v1.0)이면 새 버전 파일 이름을 따라가게 해 화면마다 이름이 달라지지 않게 한다
        document.followVersionFilename(file.getOriginalFilename());
        DocumentVersion version = documentVersionRepository.save(DocumentVersion.create(document, file, versionNo,
                targetApproval, request.documentEffectiveDate(),
                request.versionNote(), member.companyMemberId()));
        return afterVersionCreated(version);
    }

    /**
     * A-11 문서 목록 (프로젝트 멤버) — 등록일 내림차순.
     * 화면 "등록된 문서 불러오기"의 분류 탭(category)과 유형(documentType)은 함께 주면 둘 다 맞아야 한다.
     * keyword는 제목·문서 코드 부분 일치.
     */
    public PageResponse<DocumentSummaryResponse> list(UUID projectId, CurrentMember member, DocumentType documentType,
                                                      DocumentCategory category, String keyword, int page, int size) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        PageRequest pageable = PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        List<DocumentType> types = Arrays.stream(DocumentType.values())
                .filter(t -> documentType == null || t == documentType)
                .filter(t -> category == null || t.category() == category)
                .toList();
        if (types.isEmpty()) {
            return new PageResponse<>(List.of(), page, size, 0, 0);
        }
        String pattern = keyword == null || keyword.isBlank() ? "%"
                : "%" + keyword.trim().toLowerCase(Locale.ROOT).replace("\\", "\\\\").replace("%", "\\%")
                .replace("_", "\\_") + "%";
        Page<Document> documents = documentRepository.search(project, types, pattern, pageable);
        Map<UUID, DocumentVersion> latest = documents.isEmpty() ? Map.of()
                : documentVersionRepository.findLatestByDocuments(documents.getContent()).stream()
                .collect(Collectors.toMap(v -> v.getDocument().getDocumentId(), Function.identity()));
        Set<UUID> inCurrentBaseline = baselineService.findCurrentBaselineDocumentIds(project);
        Map<UUID, List<DocumentSummaryResponse.SameFileDocument>> sameFilesByDocId =
                sameFileRelations(project, latest, inCurrentBaseline);
        Map<UUID, String> names = memberNames(documents.getContent().stream().map(Document::getCreatedBy).toList());
        java.time.OffsetDateTime since = com.weave.global.util.BusinessTime.now().minus(BADGE_WINDOW);
        List<UUID> recent = latest.values().stream()
                .filter(v -> v.getCreatedAt() != null && v.getCreatedAt().isAfter(since))
                .map(DocumentVersion::getDocumentVersionId).toList();
        Set<UUID> seen = versionViewStore.seenVersionIds(member.companyMemberId(), recent);
        List<DocumentSummaryResponse> content = documents.getContent().stream()
                .map(d -> DocumentSummaryResponse.of(d, latest.get(d.getDocumentId()),
                        inCurrentBaseline.contains(d.getDocumentId()), names.get(d.getCreatedBy()),
                        sameFilesByDocId.getOrDefault(d.getDocumentId(), List.of()))
                        .withBadge(badge(latest.get(d.getDocumentId()), recent, seen)))
                .toList();
        return PageResponse.of(documents, content);
    }

    /**
     * 문서명·세부 유형 수정 (이 프로젝트의 PM). 일정·공수 자료와 문서 사이로는 바꿀 수 없고,
     * 기준선에 들어간 적이 있는 문서는 판단 근거가 바뀌지 않게 문서 유형이 바뀌는 수정을 거절한다.
     */
    @Transactional
    public DocumentSummaryResponse edit(UUID projectId, UUID documentId, CurrentMember member,
                                        com.weave.project.dto.DocumentVersionMoveDtos.EditRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Document document = getDocument(project, documentId);
        com.weave.project.entity.enums.DocumentSubtype subtype = request.documentSubtype();
        if (subtype != null) {
            if (subtype.documentType().isImpactOnly() != document.getDocumentType().isImpactOnly()) {
                throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_MOVE_INVALID);
            }
            if (subtype.documentType() != document.getDocumentType()
                    && baselineDocumentRepository.existsByDocumentVersionIn(documentVersionRepository.findAllByDocument(document))) {
                throw new BusinessException(ProjectErrorCode.DOCUMENT_TYPE_CHANGE_IN_BASELINE);
            }
        }
        document.edit(request.documentTitle(), subtype);
        DocumentVersion latest = documentVersionRepository.findLatestByDocuments(List.of(document)).stream().findFirst().orElse(null);
        return DocumentSummaryResponse.of(document, latest, baselineService.findCurrentBaselineDocumentIds(project)
                .contains(document.getDocumentId()));
    }

    /** 되돌리기: 잘못 붙은 버전을 새 문서로 떼어 낸다 (이 프로젝트의 PM). 기준선에 들어간 버전은 거절 */
    @Transactional
    public com.weave.project.dto.DocumentVersionMoveDtos.MoveResponse splitVersion(
            UUID projectId, UUID documentId, UUID documentVersionId, CurrentMember member,
            com.weave.project.dto.DocumentVersionMoveDtos.SplitRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Document source = getDocument(project, documentId);
        DocumentVersion version = movableVersion(project, source, documentVersionId);
        com.weave.project.entity.enums.DocumentSubtype subtype = request.documentSubtype() != null
                ? request.documentSubtype()
                : source.getDocumentSubtype() != null ? source.getDocumentSubtype()
                : com.weave.project.entity.enums.DocumentSubtype.defaultFor(source.getDocumentType());
        if (subtype.documentType().isImpactOnly() != source.getDocumentType().isImpactOnly()) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_MOVE_INVALID);
        }
        String title = request.documentTitle() == null || request.documentTitle().isBlank()
                ? (version.getFileObject() == null ? source.getDocumentTitle()
                : DocumentRegistrationJudgmentService.titleFromFilename(version.getFileObject().getOriginalFilename()))
                : request.documentTitle().trim();
        Document target = documentRepository.save(Document.create(project, title, subtype.documentType(), subtype,
                issueDocumentCode(project, subtype.documentType()), member.companyMemberId()));
        return moveVersion(source, version, target, 1,
                "분리: " + source.getDocumentCode() + " v" + version.getDocumentVersionNo() + "에서 새 문서로 떼어 냄", member);
    }

    /** 되돌리기: 버전을 다른 문서의 새 버전으로 옮긴다 (이 프로젝트의 PM). 기준선에 들어간 버전은 거절 */
    @Transactional
    public com.weave.project.dto.DocumentVersionMoveDtos.MoveResponse moveVersion(
            UUID projectId, UUID documentId, UUID documentVersionId, CurrentMember member,
            com.weave.project.dto.DocumentVersionMoveDtos.MoveRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Document source = getDocument(project, documentId);
        DocumentVersion version = movableVersion(project, source, documentVersionId);
        Document target = getDocument(project, request.targetDocumentId());
        if (target.getDocumentId().equals(source.getDocumentId())
                || target.getDocumentType().isImpactOnly() != source.getDocumentType().isImpactOnly()) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_MOVE_INVALID);
        }
        int versionNo = documentVersionRepository.findMaxVersionNo(target) + 1;
        return moveVersion(source, version, target, versionNo,
                "옮김: " + source.getDocumentCode() + " v" + version.getDocumentVersionNo() + "에서 옮겨 옴", member);
    }

    private DocumentVersion movableVersion(Project project, Document source, UUID documentVersionId) {
        DocumentVersion version = documentVersionRepository.findByDocumentVersionIdAndDocument(documentVersionId, source)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND));
        if (baselineDocumentRepository.existsByDocumentVersion(version)) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_MOVE_IN_BASELINE);
        }
        return version;
    }

    /** 옮긴 뒤 원래 문서의 남은 버전을 1부터 다시 매긴다. 남은 버전이 없으면 원래 문서는 휴지통으로 보낸다 */
    private com.weave.project.dto.DocumentVersionMoveDtos.MoveResponse moveVersion(
            Document source, DocumentVersion version, Document target, int versionNo, String note, CurrentMember member) {
        version.moveTo(target, versionNo, note);
        List<DocumentVersion> remaining = documentVersionRepository.findAllByDocument(source).stream()
                .filter(v -> !v.getDocumentVersionId().equals(version.getDocumentVersionId()))
                .sorted(Comparator.comparing(DocumentVersion::getDocumentVersionNo))
                .toList();
        for (int i = 0; i < remaining.size(); i++) {
            remaining.get(i).renumber(i + 1);
        }
        boolean sourceDeleted = remaining.isEmpty();
        if (sourceDeleted) {
            source.delete(member.companyMemberId());
        }
        return new com.weave.project.dto.DocumentVersionMoveDtos.MoveResponse(target.getDocumentId(),
                version.getDocumentVersionId(), versionNo, source.getDocumentId(), sourceDeleted);
    }

    /** 최근 7일 안에 등록된 최신 버전을 아직 보지 않았으면 첫 버전은 NEW, 그 뒤 버전은 NEW_VERSION */
    private static DocumentSummaryResponse.Badge badge(DocumentVersion latest, List<UUID> recent, Set<UUID> seen) {
        if (latest == null || !recent.contains(latest.getDocumentVersionId())
                || seen.contains(latest.getDocumentVersionId())) {
            return null;
        }
        return latest.getDocumentVersionNo() != null && latest.getDocumentVersionNo() > 1
                ? DocumentSummaryResponse.Badge.NEW_VERSION : DocumentSummaryResponse.Badge.NEW;
    }

    /** 문서 버전을 봤다고 남긴다 (프로젝트 멤버) — NEW·새 버전 배지를 내 화면에서만 지운다. 여러 번 불러도 같다 */
    @Transactional
    public void markSeen(UUID projectId, UUID documentId, UUID documentVersionId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        DocumentVersion version = getVersionInProject(project, documentId, documentVersionId);
        versionViewStore.markSeen(version.getDocumentVersionId(), member.companyMemberId());
    }

    /** 같은 이름 문서 확인 — "동일한 이름이 있어요" (프로젝트 멤버) */
    public DocumentNameCheckResponse checkName(UUID projectId, CurrentMember member, String documentTitle) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        if (documentTitle == null || documentTitle.isBlank()) {
            return new DocumentNameCheckResponse(false, null, null, null, 1);
        }
        return documentRepository.findSameTitle(project, documentTitle.trim()).stream().findFirst()
                .map(d -> {
                    int latest = documentVersionRepository.findMaxVersionNo(d);
                    return new DocumentNameCheckResponse(true, d.getDocumentId(), d.getDocumentCode(), latest,
                            latest + 1);
                })
                .orElse(new DocumentNameCheckResponse(false, null, null, null, 1));
    }

    /**
     * A-34 버전 승인 상태·적용일 변경 (이 프로젝트의 PM). 기준선에 들어 있는 초안을 승인하면 "검토 중" → "기준 적용".
     * 승인된 버전이 기준선에 들어가 판단에 쓰였으면 초안으로 되돌릴 수 없다 (판단 근거 보존).
     */
    @Transactional
    public DocumentVersionResponse updateVersion(UUID projectId, UUID documentId, UUID documentVersionId,
                                                 CurrentMember member, DocumentVersionUpdateRequest request) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        DocumentVersion version = getVersionInProject(project, documentId, documentVersionId);
        if (request.documentApprovalStatus() == DocumentApprovalStatus.DRAFT && version.isApproved()
                && baselineDocumentRepository.existsByDocumentVersion(version)) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_IN_BASELINE);
        }
        if (request.documentApprovalStatus() != null) {
            version.changeApprovalStatus(request.documentApprovalStatus());
        }
        if (request.documentEffectiveDate() != null) {
            version.changeEffectiveDate(request.documentEffectiveDate());
        }
        return toVersionResponses(List.of(version)).get(0);
    }

    /** A-14 버전 이력 (프로젝트 멤버) — 버전 번호 내림차순 */
    public PageResponse<DocumentVersionResponse> listVersions(UUID projectId, UUID documentId, CurrentMember member,
                                                              int page, int size) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        Document document = getDocument(project, documentId);
        Page<DocumentVersion> versions = documentVersionRepository.findByDocument(document,
                PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "documentVersionNo")));
        return PageResponse.of(versions, toVersionResponses(versions.getContent()));
    }

    /** 문서 삭제 (이 프로젝트의 PM) — 소프트 삭제. 현재 기준선에 포함된 문서는 기준선에서 먼저 빼야 한다 */
    @Transactional
    public void delete(UUID projectId, UUID documentId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Document document = getDocument(project, documentId);
        if (baselineService.findCurrentBaselineDocumentIds(project).contains(documentId)) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_IN_CURRENT_BASELINE);
        }
        document.delete(member.companyMemberId());
    }

    /** 휴지통 목록 (프로젝트 멤버) — 최근 삭제 순 */
    public List<com.weave.project.dto.DocumentTrashResponse> listTrash(UUID projectId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        return documentRepository.findByProjectAndDeletedAtIsNotNullOrderByDeletedAtDesc(project).stream().map(d -> {
            List<DocumentVersion> versions = documentVersionRepository.findAllByDocument(d);
            return new com.weave.project.dto.DocumentTrashResponse(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentCode(),
                    d.getDocumentType(), versions.size(), d.getDeletedAt(),
                    !versions.isEmpty() && baselineDocumentRepository.existsByDocumentVersionIn(versions));
        }).toList();
    }

    /** 휴지통에서 복원 (이 프로젝트의 PM) */
    @Transactional
    public void restore(UUID projectId, UUID documentId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        getTrashed(project, documentId).restore();
    }

    /**
     * 완전 삭제 (이 프로젝트의 PM) — 휴지통에 있는 문서만. 버전·청크·파일 기록과 저장소 파일을 지운다.
     * 과거 기준선에 쓰인 문서는 판단 기록의 근거라 지우지 않는다.
     * AI 벡터 DB의 임베딩은 남지만, 검색은 백엔드가 준 청크 ID 안에서만 하므로 다시 쓰이지 않는다.
     */
    @Transactional
    public void purge(UUID projectId, UUID documentId, CurrentMember member) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Document document = getTrashed(project, documentId);
        List<DocumentVersion> versions = documentVersionRepository.findAllByDocument(document);
        if (!versions.isEmpty() && baselineDocumentRepository.existsByDocumentVersionIn(versions)) {
            throw new BusinessException(ProjectErrorCode.DOCUMENT_USED_IN_BASELINE_HISTORY);
        }
        List<FileObject> files = versions.stream().map(DocumentVersion::getFileObject).distinct().toList();
        if (!versions.isEmpty()) {
            documentChunkRepository.deleteByVersions(versions);
        }
        documentVersionRepository.deleteAll(versions);
        documentVersionRepository.flush();
        List<String> keys = new ArrayList<>();
        for (FileObject f : files) {
            if (documentVersionRepository.countByFileObject(f) == 0) {
                keys.add(f.getObjectKey());
                fileObjectRepository.delete(f);
            }
        }
        documentRepository.delete(document);
        // 저장소 파일은 DB 삭제가 확정된 뒤에 지운다 (실패해도 DB는 이미 정리됨 → 로그만)
        Runnable removeFiles = () -> {
            for (String key : keys) {
                try {
                    objectStorage.deleteObject(key);
                } catch (RuntimeException e) {
                    org.slf4j.LoggerFactory.getLogger(DocumentService.class).warn("문서 파일 삭제 실패: {}", key, e);
                }
            }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            removeFiles.run();
                        }
                    });
        } else {
            removeFiles.run();
        }
    }

    private Document getTrashed(Project project, UUID documentId) {
        return documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNotNull(documentId, project)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_NOT_FOUND));
    }

    /**
     * 같은 내용의 파일(sha256)을 중복 등록하지 않게 확인한다.
     * - 휴지통에 있는 경우: 복원 안내
     * - 이전 등록본이 추출 실패(FAILED)인 경우: 재등록을 막지 않음
     * - 문서 유형·승인 상태·효력일이 다른 경우: 별도 계약 맥락으로 간주해 자동 병합·차단하지 않음
     */
    private void rejectDuplicateFile(Project project, FileObject file, DocumentType targetType,
                                     DocumentApprovalStatus targetApproval, LocalDate targetEffectiveDate) {
        if (file == null || file.getSha256() == null) {
            return;
        }
        duplicateMessage(project, file.getSha256(), file.getFileObjectId(),
                targetType, targetApproval, targetEffectiveDate)
                .ifPresent(message -> {
                    throw new BusinessException(ProjectErrorCode.DOCUMENT_DUPLICATE_FILE, message);
                });
    }

    /** 같은 내용의 파일이 이 프로젝트에 있으면 안내 문구 (exceptFileObjectId는 방금 올린 자기 자신) */
    public Optional<String> duplicateMessage(Project project, String sha256, UUID exceptFileObjectId) {
        return duplicateMessage(project, sha256, exceptFileObjectId, null, null, null);
    }

    public Optional<String> duplicateMessage(Project project, String sha256, UUID exceptFileObjectId,
                                             DocumentType targetType, DocumentApprovalStatus targetApproval,
                                             LocalDate targetEffectiveDate) {
        boolean hasContext = targetType != null;
        return documentVersionRepository.findSameFileInProject(project, sha256).stream()
                .filter(v -> exceptFileObjectId == null || !v.getFileObject().getFileObjectId().equals(exceptFileObjectId))
                .filter(v -> {
                    Document d = v.getDocument();
                    if (d.isDeleted()) {
                        return true;
                    }
                    if (v.getExtractionStatus() == ProcessingStatus.FAILED) {
                        return false;
                    }
                    if (!hasContext) {
                        return true;
                    }
                    return d.getDocumentType() == targetType
                            && v.getDocumentApprovalStatus() == targetApproval
                            && Objects.equals(v.getDocumentEffectiveDate(), targetEffectiveDate);
                })
                .findFirst()
                .map(v -> {
                    Document d = v.getDocument();
                    return d.isDeleted()
                            ? "같은 내용의 파일이 휴지통에 있는 " + d.getDocumentCode() + " 문서의 V" + v.getDocumentVersionNo() + "(" + v.getFileObject().getOriginalFilename() + ")로 올라가 있어요. 휴지통에서 복원해 주세요."
                            : "같은 내용의 파일이 이미 " + d.getDocumentCode() + " 문서의 V" + v.getDocumentVersionNo() + "(" + v.getFileObject().getOriginalFilename() + ")로 올라가 있어요.";
                });
    }

    /** 파일을 고른 순간 화면이 미리 확인한다 (프로젝트 멤버). 중복이 아니면 message는 null */
    public com.weave.project.dto.DuplicateFileResponse checkDuplicate(UUID projectId, CurrentMember member, String sha256) {
        return checkDuplicate(projectId, member, sha256, null, null, null);
    }

    public com.weave.project.dto.DuplicateFileResponse checkDuplicate(UUID projectId, CurrentMember member, String sha256,
                                                                      DocumentType documentType,
                                                                      DocumentApprovalStatus documentApprovalStatus,
                                                                      LocalDate documentEffectiveDate) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        String message = sha256 == null || !sha256.matches("[0-9a-f]{64}") ? null
                : duplicateMessage(project, sha256, null, documentType, documentApprovalStatus, documentEffectiveDate)
                        .orElse(null);
        return new com.weave.project.dto.DuplicateFileResponse(message != null, message);
    }

    private Map<UUID, List<DocumentSummaryResponse.SameFileDocument>> sameFileRelations(
            Project project, Map<UUID, DocumentVersion> latestByDocId, Set<UUID> inCurrentBaseline) {
        Set<String> sha256s = latestByDocId.values().stream()
                .map(v -> v.getFileObject() == null ? null : v.getFileObject().getSha256())
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (sha256s.isEmpty()) {
            return Map.of();
        }
        Map<String, List<DocumentVersion>> bySha = documentVersionRepository.findActiveByProjectAndSha256In(project, sha256s)
                .stream()
                .collect(Collectors.groupingBy(v -> v.getFileObject().getSha256()));
        Map<UUID, List<DocumentSummaryResponse.SameFileDocument>> result = new HashMap<>();
        for (Map.Entry<UUID, DocumentVersion> entry : latestByDocId.entrySet()) {
            UUID docId = entry.getKey();
            FileObject fo = entry.getValue().getFileObject();
            if (fo == null || fo.getSha256() == null) {
                continue;
            }
            Map<UUID, DocumentSummaryResponse.SameFileDocument> others = new LinkedHashMap<>();
            for (DocumentVersion v : bySha.getOrDefault(fo.getSha256(), List.of())) {
                Document other = v.getDocument();
                UUID otherId = other.getDocumentId();
                if (otherId.equals(docId) || others.containsKey(otherId)) {
                    continue;
                }
                others.put(otherId, new DocumentSummaryResponse.SameFileDocument(
                        otherId, other.getDocumentCode(), other.getDocumentTitle(), other.getDocumentType(),
                        v.getDocumentVersionNo(), v.getDocumentApprovalStatus(), v.getExtractionStatus(),
                        inCurrentBaseline.contains(otherId)));
            }
            if (!others.isEmpty()) {
                List<DocumentSummaryResponse.SameFileDocument> sorted = others.values().stream()
                        .sorted(Comparator
                                .comparing((DocumentSummaryResponse.SameFileDocument s) -> s.processingStatus() != ProcessingStatus.READY)
                                .thenComparing(s -> !s.includedInCurrentBaseline())
                                .thenComparing(DocumentSummaryResponse.SameFileDocument::documentCode,
                                        Comparator.nullsLast(String::compareTo)))
                        .toList();
                result.put(docId, sorted);
            }
        }
        return result;
    }

    /** 프로젝트 안의 문서 버전. 문서나 버전이 없으면 PROJECT_DOCUMENT_VERSION_NOT_FOUND */
    public DocumentVersion getVersionInProject(Project project, UUID documentId, UUID documentVersionId) {
        return documentRepository.findByDocumentIdAndProject(documentId, project)
                .flatMap(d -> documentVersionRepository.findByDocumentVersionIdAndDocument(documentVersionId, d))
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND));
    }

    private Document getDocument(Project project, UUID documentId) {
        return documentRepository.findByDocumentIdAndProjectAndDeletedAtIsNull(documentId, project)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_NOT_FOUND));
    }

    private static DocumentApprovalStatus approvalOrDraft(DocumentApprovalStatus status) {
        return status == null ? DocumentApprovalStatus.DRAFT : status;
    }

    /** 유형 앞자리 + 프로젝트 안 일련번호 3자리 (예: CTR-001). 프로젝트를 잠근 상태에서 부른다 */
    String issueDocumentCode(Project project, DocumentType type) {
        String prefix = type.codePrefix() + "-";
        int max = documentRepository.findCodesStartingWith(project, prefix + "%").stream()
                .map(code -> code.substring(prefix.length()))
                .filter(rest -> rest.matches("\\d+"))
                .mapToInt(Integer::parseInt)
                .max().orElse(0);
        return prefix + String.format("%03d", max + 1);
    }

    private void rejectImmediateBaselineApply(DocumentType type, BaselineApplyRequest apply) {
        if (apply == null) {
            return;
        }
        if (type.isImpactOnly()) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT,
                    "일정·공수 자료는 계약 판단 기준선에 포함할 수 없습니다.");
        }
        throw new BusinessException(ProjectErrorCode.BASELINE_DOCUMENT_NOT_READY,
                "문서를 먼저 등록하고 색인이 완료된 후 기준선에 추가해 주세요.");
    }

    private DocumentCreateResponse afterVersionCreated(DocumentVersion version) {
        if (!version.getDocument().getDocumentType().isImpactOnly()) {
            ingestRequester.request(version);   // 커밋 후 처리됨 (DocumentIngestEventListener)
        }
        return DocumentCreateResponse.of(version, null);
    }

    private List<DocumentVersionResponse> toVersionResponses(List<DocumentVersion> versions) {
        if (versions.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<Integer>> baselineNos = new HashMap<>();
        for (Object[] row : baselineDocumentRepository.findBaselineVersionNos(versions)) {
            baselineNos.computeIfAbsent((UUID) row[0], k -> new ArrayList<>()).add((Integer) row[1]);
        }
        Map<UUID, String> names = memberNames(versions.stream().map(DocumentVersion::getCreatedBy).toList());
        return versions.stream()
                .map(v -> DocumentVersionResponse.of(v, baselineNos.getOrDefault(v.getDocumentVersionId(), List.of()),
                        names.get(v.getCreatedBy())))
                .toList();
    }

    /** 등록자 이름 (#126). 조회에 실패해도 목록은 이름 없이 돌려준다 */
    private Map<UUID, String> memberNames(Collection<UUID> companyMemberIds) {
        List<UUID> ids = companyMemberIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        try {
            Map<UUID, String> names = new HashMap<>();
            projectIdentityGatewayProvider.getObject().getMemberSummaries(ids)
                    .forEach((id, member) -> names.put(id, member.memberName()));
            return names;
        } catch (RuntimeException e) {
            return Map.of();
        }
    }
}
