package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.response.PageRequests;
import com.weave.global.response.PageResponse;
import com.weave.project.dto.BaselineChangeRequest;
import com.weave.project.dto.DocumentCreateRequest;
import com.weave.project.dto.DocumentCreateResponse;
import com.weave.project.dto.DocumentSummaryResponse;
import com.weave.project.dto.DocumentVersionCreateRequest;
import com.weave.project.dto.DocumentVersionResponse;
import com.weave.project.dto.DocumentVersionUpdateRequest;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.DocumentApprovalStatus;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A. 문서·버전 (A-11 ~ A-14, A-34). 버전을 등록하면 색인 요청 이벤트를 발행한다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentService {

    private final DocumentRepository documentRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final BaselineDocumentRepository baselineDocumentRepository;
    private final FileObjectService fileObjectService;
    private final BaselineService baselineService;
    private final DocumentIngestRequester ingestRequester;
    private final ProjectAccessChecker accessChecker;

    /** A-12 문서 등록 — 첫 버전 (이 프로젝트의 PM) */
    @Transactional
    public DocumentCreateResponse create(UUID projectId, CurrentMember member, DocumentCreateRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        validateBaselineChange(request.documentApprovalStatus(), request.baselineChange());
        FileObject file = fileObjectService.getContractDocumentFile(project, request.fileObjectId());

        Document document = documentRepository.save(Document.create(project, request.documentTitle().trim(),
                request.documentType(), member.companyMemberId()));
        DocumentVersion version = documentVersionRepository.save(DocumentVersion.create(document, file, 1,
                request.documentApprovalStatus(), request.documentEffectiveDate(), member.companyMemberId()));
        return afterVersionCreated(project, version, request.baselineChange(), member);
    }

    /** A-13 새 버전 등록 (이 프로젝트의 PM) */
    @Transactional
    public DocumentCreateResponse addVersion(UUID projectId, UUID documentId, CurrentMember member,
                                             DocumentVersionCreateRequest request) {
        Project project = accessChecker.getProjectAsPmForUpdate(projectId, member);
        Document document = getDocument(project, documentId);
        validateBaselineChange(request.documentApprovalStatus(), request.baselineChange());
        FileObject file = fileObjectService.getContractDocumentFile(project, request.fileObjectId());

        int versionNo = documentVersionRepository.findMaxVersionNo(document) + 1;
        DocumentVersion version = documentVersionRepository.save(DocumentVersion.create(document, file, versionNo,
                request.documentApprovalStatus(), request.documentEffectiveDate(), member.companyMemberId()));
        return afterVersionCreated(project, version, request.baselineChange(), member);
    }

    /** A-11 문서 목록 (프로젝트 멤버) — 등록일 내림차순 */
    public PageResponse<DocumentSummaryResponse> list(UUID projectId, CurrentMember member, DocumentType documentType,
                                                      int page, int size) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        PageRequest pageable = PageRequests.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Document> documents = documentType == null
                ? documentRepository.findByProject(project, pageable)
                : documentRepository.findByProjectAndDocumentType(project, documentType, pageable);

        Map<UUID, DocumentVersion> latest = documents.isEmpty() ? Map.of()
                : documentVersionRepository.findLatestByDocuments(documents.getContent()).stream()
                .collect(Collectors.toMap(v -> v.getDocument().getDocumentId(), Function.identity()));
        Set<UUID> inCurrentBaseline = baselineService.findCurrentBaselineDocumentIds(project);

        List<DocumentSummaryResponse> content = documents.getContent().stream()
                .map(d -> DocumentSummaryResponse.of(d, latest.get(d.getDocumentId()),
                        inCurrentBaseline.contains(d.getDocumentId())))
                .toList();
        return PageResponse.of(documents, content);
    }

    /** A-34 버전 승인 상태 변경 (이 프로젝트의 PM) */
    @Transactional
    public DocumentVersionResponse updateVersion(UUID projectId, UUID documentId, UUID documentVersionId,
                                                 CurrentMember member, DocumentVersionUpdateRequest request) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        DocumentVersion version = getVersionInProject(project, documentId, documentVersionId);

        if (request.documentApprovalStatus() == DocumentApprovalStatus.DRAFT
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

    /** 프로젝트 안의 문서 버전. 문서나 버전이 없으면 PROJECT_DOCUMENT_VERSION_NOT_FOUND */
    public DocumentVersion getVersionInProject(Project project, UUID documentId, UUID documentVersionId) {
        return documentRepository.findByDocumentIdAndProject(documentId, project)
                .flatMap(d -> documentVersionRepository.findByDocumentVersionIdAndDocument(documentVersionId, d))
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND));
    }

    private Document getDocument(Project project, UUID documentId) {
        return documentRepository.findByDocumentIdAndProject(documentId, project)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.DOCUMENT_NOT_FOUND));
    }

    /** baselineChange는 APPROVED로 등록할 때만 */
    private void validateBaselineChange(DocumentApprovalStatus status, BaselineChangeRequest baselineChange) {
        if (baselineChange != null && status != DocumentApprovalStatus.APPROVED) {
            throw new BusinessException(ProjectErrorCode.BASELINE_DOCUMENT_NOT_APPROVED);
        }
    }

    private DocumentCreateResponse afterVersionCreated(Project project, DocumentVersion version,
                                                       BaselineChangeRequest baselineChange, CurrentMember member) {
        UUID createdBaselineId = null;
        if (baselineChange != null) {
            createdBaselineId = baselineService
                    .createWithNewVersion(project, version, baselineChange, member.companyMemberId())
                    .baselineId();
        }
        ingestRequester.request(version);   // 커밋 후 처리됨 (DocumentIngestEventListener)
        return DocumentCreateResponse.of(version, createdBaselineId);
    }

    private List<DocumentVersionResponse> toVersionResponses(List<DocumentVersion> versions) {
        if (versions.isEmpty()) {
            return List.of();
        }
        Map<UUID, List<Integer>> baselineNos = new HashMap<>();
        for (Object[] row : baselineDocumentRepository.findBaselineVersionNos(versions)) {
            baselineNos.computeIfAbsent((UUID) row[0], k -> new ArrayList<>()).add((Integer) row[1]);
        }
        return versions.stream()
                .map(v -> DocumentVersionResponse.of(v, baselineNos.getOrDefault(v.getDocumentVersionId(), List.of())))
                .toList();
    }
}
