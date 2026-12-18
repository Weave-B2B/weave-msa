package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.DocumentRegistrationJudgmentDtos.JudgmentResponse;
import com.weave.project.dto.DocumentRegistrationJudgmentDtos.Link;
import com.weave.project.dto.DocumentRegistrationJudgmentDtos.Status;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.DocumentSubtype;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.service.DocumentRegistrationAiClient.AiJudgment;
import com.weave.project.service.DocumentRegistrationAiClient.ArchiveDocument;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 문서 자동 등록 판단 (이 프로젝트의 PM). 저장은 하지 않는다 — 화면이 판단을 받아 기존 등록 API(A-12·A-13)로 등록한다.
 * PDF는 AI 서버가 첫 쪽과 보관함 목록으로 판단하고, 일정·공수 XLSX는 종류가 정해져 있어 이름으로만 버전을 찾는다.
 * AI가 없거나 실패하면 FAILED로 돌려준다. 화면은 이 파일을 "직접 확인"으로 표시한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DocumentRegistrationJudgmentService {

    private final ProjectAccessChecker accessChecker;
    private final FileObjectService fileObjectService;
    private final DocumentRepository documentRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final DocumentRegistrationAiClient aiClient;

    public JudgmentResponse judge(UUID projectId, CurrentMember member, UUID fileObjectId) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        FileObject file = fileObjectService.getRegistrableFile(project, fileObjectId);
        List<Document> documents = documentRepository.findByProjectAndDeletedAtIsNull(project);
        Map<UUID, DocumentVersion> latest = documents.isEmpty() ? Map.of()
                : documentVersionRepository.findLatestByDocuments(documents).stream()
                .collect(Collectors.toMap(v -> v.getDocument().getDocumentId(), Function.identity(), (a, b) -> a));
        if (file.getFilePurpose() == FilePurpose.IMPACT_WORKBOOK) {
            return judgeWorkbook(file, documents, latest);
        }
        List<ArchiveDocument> archive = documents.stream()
                .filter(d -> !d.getDocumentType().isImpactOnly())
                .map(d -> {
                    DocumentVersion v = latest.get(d.getDocumentId());
                    return new ArchiveDocument(d.getDocumentId().toString(), d.getDocumentTitle(), d.getDocumentCode(),
                            subtypeOf(d).name(), v == null ? null : v.getDocumentVersionNo(),
                            v == null || v.getFileObject() == null ? null : v.getFileObject().getOriginalFilename());
                })
                .toList();
        Optional<AiJudgment> result;
        try {
            result = aiClient.judge(project.getProjectId(), file.getObjectKey(), file.getMimeType(), file.getOriginalFilename(), archive);
        } catch (RuntimeException e) {
            log.warn("문서 자동 등록 판단 실패 fileObjectId={} cause={}", fileObjectId, e.getClass().getSimpleName());
            return JudgmentResponse.failed(fileObjectId, titleFromFilename(file.getOriginalFilename()),
                    "AI 판단에 실패했어요. 종류와 버전을 직접 확인해 주세요.");
        }
        if (result.isEmpty()) {
            return JudgmentResponse.failed(fileObjectId, titleFromFilename(file.getOriginalFilename()),
                    "AI 판단을 쓸 수 없어요. 종류와 버전을 직접 확인해 주세요.");
        }
        return toResponse(fileObjectId, file, result.get(), documents);
    }

    private JudgmentResponse toResponse(UUID fileObjectId, FileObject file, AiJudgment ai, List<Document> documents) {
        DocumentSubtype subtype = parseSubtype(ai.subtype());
        boolean subtypeConfident = subtype != null && "high".equals(ai.subtypeConfidence());
        if (subtype == null || subtype == DocumentSubtype.IMPACT_WORKBOOK) subtype = DocumentSubtype.UNCLASSIFIED;
        Link link = parseLink(ai.link());
        Document target = null;
        if (link != Link.NEW) {
            UUID id = parseUuid(ai.linkDocumentId());
            target = documents.stream().filter(d -> d.getDocumentId().equals(id)
                    && !d.getDocumentType().isImpactOnly()).findFirst().orElse(null);
        }
        boolean linkConfident = "high".equals(ai.linkConfidence());
        if (link != Link.NEW && target == null) {
            link = Link.NEW;
            linkConfident = false;
        }
        if (target != null) {
            // 새 버전은 원래 문서의 종류를 따른다 (등록 API도 문서의 종류로 저장한다)
            subtype = subtypeOf(target);
        }
        String title = target != null ? target.getDocumentTitle()
                : Optional.ofNullable(ai.title()).map(String::trim).filter(s -> !s.isEmpty())
                .orElse(titleFromFilename(file.getOriginalFilename()));
        if (title.length() > 500) title = title.substring(0, 500);
        return new JudgmentResponse(fileObjectId, Status.JUDGED, subtype, subtype.documentType(), subtype.group(),
                subtype.label(), subtypeConfident, title, ai.docNumber(), ai.versionLabel(), parseDate(ai.effectiveDate()),
                Boolean.TRUE.equals(ai.draftOrUnapproved()), ai.draftEvidence(), link,
                target == null ? null : target.getDocumentId(), target == null ? null : target.getDocumentTitle(),
                linkConfident, !subtypeConfident || !linkConfident, Boolean.TRUE.equals(ai.scanned()), ai.reason(), null, ai.masking());
    }

    /** 일정·공수 자료는 종류가 하나라 판단하지 않는다. 같은 이름(버전 꼬리 제외)의 일정·공수 문서가 있으면 새 버전이다 */
    private JudgmentResponse judgeWorkbook(FileObject file, List<Document> documents, Map<UUID, DocumentVersion> latest) {
        String stem = stem(file.getOriginalFilename());
        Document target = documents.stream()
                .filter(d -> d.getDocumentType() == DocumentType.IMPACT_WORKBOOK)
                .filter(d -> stem.equals(stem(d.getDocumentTitle())) || Optional.ofNullable(latest.get(d.getDocumentId()))
                        .map(v -> v.getFileObject() == null ? null : stem(v.getFileObject().getOriginalFilename()))
                        .filter(stem::equals).isPresent())
                .findFirst().orElse(null);
        DocumentSubtype subtype = DocumentSubtype.IMPACT_WORKBOOK;
        return new JudgmentResponse(file.getFileObjectId(), Status.JUDGED, subtype, subtype.documentType(),
                subtype.group(), subtype.label(), true,
                target == null ? titleFromFilename(file.getOriginalFilename()) : target.getDocumentTitle(),
                null, null, null, false, null, target == null ? Link.NEW : Link.NEW_VERSION,
                target == null ? null : target.getDocumentId(), target == null ? null : target.getDocumentTitle(),
                true, false, false, target == null ? "일정·공수 자료로 등록해요." : "같은 이름의 일정·공수 자료가 있어 새 버전으로 붙여요.",
                null, null);
    }

    static DocumentSubtype subtypeOf(Document d) {
        return d.getDocumentSubtype() != null ? d.getDocumentSubtype() : DocumentSubtype.defaultFor(d.getDocumentType());
    }

    private static DocumentSubtype parseSubtype(String value) {
        try {
            return value == null ? null : DocumentSubtype.valueOf(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Link parseLink(String value) {
        if ("new_version".equals(value)) return Link.NEW_VERSION;
        if ("same_as_existing".equals(value)) return Link.SAME_AS_EXISTING;
        return Link.NEW;
    }

    private static UUID parseUuid(String value) {
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static LocalDate parseDate(String value) {
        try {
            return value == null || value.isBlank() ? null : LocalDate.parse(value.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String titleFromFilename(String filename) {
        if (filename == null) return "이름 없는 문서";
        int dot = filename.lastIndexOf('.');
        String base = (dot > 0 ? filename.substring(0, dot) : filename).trim();
        return base.isEmpty() ? "이름 없는 문서" : base;
    }

    /** 확장자·버전 꼬리(-v2.0, _v3, (2) 등)를 떼고 소문자로 — 같은 문서의 다른 버전 파일 이름을 맞춘다 */
    static String stem(String name) {
        String base = titleFromFilename(name).toLowerCase(Locale.ROOT);
        return base.replaceAll("[\\s_-]*(\\(\\d+\\)|v\\d+(\\.\\d+)*|ver\\s*\\d+(\\.\\d+)*|최종\\S*)$", "").trim();
    }
}
