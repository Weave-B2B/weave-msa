package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.storage.ObjectStorage;
import com.weave.global.storage.PresignedUrl;
import com.weave.project.dto.FileCompleteResponse;
import com.weave.project.dto.FileDownloadUrlResponse;
import com.weave.project.dto.FileUploadUrlRequest;
import com.weave.project.dto.FileUploadUrlResponse;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.FileObjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

/**
 * A. 파일 (A-08, A-09, A-10). 파일 내용은 서버를 거치지 않고 Presigned URL로 S3에 직접 올리고 받는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FileObjectService {

    /** 당분간 PDF만 */
    public static final Set<String> ALLOWED_MIME_TYPES = Set.of("application/pdf");
    public static final String XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    public static final long MAX_WORKBOOK_BYTES = 10_485_760L;

    private final FileObjectRepository fileObjectRepository;
    private final ObjectStorage objectStorage;
    private final ProjectAccessChecker accessChecker;
    private final com.weave.project.repository.DocumentVersionRepository documentVersionRepository;

    /** A-08 업로드 URL 발급 (프로젝트 멤버) */
    @Transactional
    public FileUploadUrlResponse issueUploadUrl(UUID projectId, CurrentMember member, FileUploadUrlRequest request) {
        // 문서함 문서(계약 문서·일정 공수 자료)는 이 프로젝트의 PM만 등록하므로 업로드 URL도 PM에게만 준다.
        // 멤버가 받으면 업로드 뒤 등록에서 막혀 주인 없는 파일이 남는다. 요청 첨부 등 다른 용도는 멤버도 받는다.
        boolean documentFile = request.filePurpose() == FilePurpose.CONTRACT_DOCUMENT
                || request.filePurpose() == FilePurpose.IMPACT_WORKBOOK;
        Project project = documentFile ? accessChecker.getProjectAsPm(projectId, member)
                : accessChecker.getProjectAsMember(projectId, member);
        boolean impact = request.filePurpose() == FilePurpose.IMPACT_WORKBOOK;
        if (impact ? !XLSX_MIME.equals(request.mimeType())
                || !request.originalFilename().toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")
                || request.sizeBytes() > MAX_WORKBOOK_BYTES
                : !ALLOWED_MIME_TYPES.contains(request.mimeType())) {
            throw new BusinessException(ProjectErrorCode.FILE_TYPE_NOT_ALLOWED);
        }

        // 문서·일정 자료는 같은 내용의 파일을 저장소에 두 번 올리지 않는다 (등록 때도 한 번 더 확인)
        // 추출에 실패한 등록본은 다시 올릴 수 있어야 하므로 막지 않는다 (등록 시 확인과 같은 기준, #91)
        if ((impact || request.filePurpose() == FilePurpose.CONTRACT_DOCUMENT) && request.sha256() != null) {
            documentVersionRepository.findSameFileInProject(project, request.sha256()).stream()
                    .filter(v -> v.getDocument().isDeleted() || v.getExtractionStatus() != ProcessingStatus.FAILED)
                    .findFirst().ifPresent(v -> {
                var d = v.getDocument();
                throw new BusinessException(ProjectErrorCode.DOCUMENT_DUPLICATE_FILE, d.isDeleted()
                        ? "같은 내용의 파일이 휴지통에 있는 " + d.getDocumentCode() + " 문서의 V" + v.getDocumentVersionNo() + "(" + v.getFileObject().getOriginalFilename() + ")로 올라가 있어요. 휴지통에서 복원해 주세요."
                        : "같은 내용의 파일이 이미 " + d.getDocumentCode() + " 문서의 V" + v.getDocumentVersionNo() + "(" + v.getFileObject().getOriginalFilename() + ")로 올라가 있어요.");
            });
        }

        // 키: {companyId}/{projectId}/{임의 UUID} — 원본 파일명은 키에 넣지 않는다
        String objectKey = member.companyId() + "/" + project.getProjectId() + "/" + UUID.randomUUID();
        FileObject file = fileObjectRepository.save(FileObject.createPending(member.companyId(), project, objectKey,
                request.originalFilename(), request.mimeType(), request.sizeBytes(), request.sha256(),
                request.filePurpose(), member.companyMemberId()));

        PresignedUrl url = objectStorage.presignUpload(objectKey, file.getMimeType());
        return new FileUploadUrlResponse(file.getFileObjectId(), url.url(), "PUT",
                Map.of("Content-Type", file.getMimeType()), url.expiresAt());
    }

    /**
     * A-09 업로드 완료 처리 (업로드 URL을 발급받은 본인).
     * S3에 파일이 없거나 크기가 다르면 FAILED로 바꾸고 409 — 상태 변경은 오류여도 커밋한다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public FileCompleteResponse complete(UUID projectId, UUID fileObjectId, CurrentMember member) {
        Project project = accessChecker.getProjectAsMember(projectId, member);
        FileObject file = getFileInProject(project, fileObjectId, member);
        if (!file.isCreatedBy(member.companyMemberId())) {
            throw new BusinessException(GlobalErrorCode.FORBIDDEN);
        }
        if (file.isUploaded()) {
            return new FileCompleteResponse(file.getFileObjectId(), file.getUploadStatus());
        }

        OptionalLong storedSize = objectStorage.findObjectSize(file.getObjectKey());
        if (storedSize.isEmpty() || storedSize.getAsLong() != file.getSizeBytes()) {
            file.markFailed();
            throw new BusinessException(ProjectErrorCode.FILE_UPLOAD_MISMATCH);
        }
        file.markUploaded();
        return new FileCompleteResponse(file.getFileObjectId(), file.getUploadStatus());
    }

    /** A-10 다운로드 URL 발급 (프로젝트 멤버). disposition: inline | attachment */
    public FileDownloadUrlResponse issueDownloadUrl(UUID projectId, UUID fileObjectId, String disposition,
                                                    CurrentMember member) {
        boolean inline = switch (disposition) {
            case "inline" -> true;
            case "attachment" -> false;
            default -> throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "disposition: inline, attachment 중 하나여야 합니다.");
        };
        Project project = accessChecker.getProjectAsMember(projectId, member);
        FileObject file = getFileInProject(project, fileObjectId, member);
        if (!file.isUploaded()) {
            throw new BusinessException(ProjectErrorCode.FILE_NOT_UPLOADED);
        }
        String filename = downloadFilename(file);
        PresignedUrl url = objectStorage.presignDownload(file.getObjectKey(), filename, file.getMimeType(), inline);
        return new FileDownloadUrlResponse(url.url(), filename, file.getMimeType(), url.expiresAt());
    }

    private static final java.util.regex.Pattern UNSAFE_FILENAME = java.util.regex.Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    /**
     * 내려받기 이름. 문서 버전에 쓰인 파일이면 {문서 코드}_{문서명}_v{버전}.{확장자}로 정리하고(원본 이름은 버전 기록에 남는다),
     * 문서에 쓰이지 않은 파일은 원본 이름 그대로다. 문서명·버전을 고치면 다음 내려받기부터 따라 바뀐다.
     */
    String downloadFilename(FileObject file) {
        return documentVersionRepository.findByFileObject(file).stream()
                .filter(v -> v.getDocument() != null && v.getDocument().getDeletedAt() == null)
                .findFirst()
                .map(v -> organizedFilename(v.getDocument().getDocumentCode(), v.getDocument().getDocumentTitle(),
                        v.getDocumentVersionNo(), file.getOriginalFilename()))
                .orElse(file.getOriginalFilename());
    }

    static String organizedFilename(String documentCode, String title, Integer versionNo, String originalFilename) {
        String original = originalFilename == null ? "" : originalFilename;
        int dot = original.lastIndexOf('.');
        String ext = dot > 0 && dot < original.length() - 1 ? original.substring(dot) : "";
        StringBuilder name = new StringBuilder();
        if (documentCode != null && !documentCode.isBlank()) name.append(documentCode.trim()).append('_');
        name.append(title == null || title.isBlank() ? "문서" : title.trim());
        if (versionNo != null) name.append("_v").append(versionNo);
        String safe = UNSAFE_FILENAME.matcher(name).replaceAll("_");
        if (safe.length() > 200) safe = safe.substring(0, 200);
        return safe + ext;
    }

    /**
     * 문서 버전에 쓸 파일 확인 (A-12, A-13).
     * 같은 회사에 없으면 404, 다른 프로젝트면 403, 업로드 전이면 409, 용도가 CONTRACT_DOCUMENT가 아니면 409.
     */
    public FileObject getContractDocumentFile(Project project, UUID fileObjectId) {
        return getDocumentFile(project, fileObjectId, false);
    }

    /** 자동 등록 판단에 쓸 파일 — 계약 문서(PDF)나 일정·공수 자료(XLSX) 중 하나 */
    public FileObject getRegistrableFile(Project project, UUID fileObjectId) {
        FileObject file = fileObjectRepository.findByFileObjectIdAndCompanyId(fileObjectId, project.getCompanyId())
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.FILE_NOT_FOUND));
        return getDocumentFile(project, fileObjectId, file.getFilePurpose() == FilePurpose.IMPACT_WORKBOOK);
    }

    public FileObject getImpactWorkbookFile(Project project, UUID fileObjectId) {
        return getDocumentFile(project, fileObjectId, true);
    }

    private FileObject getDocumentFile(Project project, UUID fileObjectId, boolean impact) {
        FileObject file = fileObjectRepository.findByFileObjectIdAndCompanyId(fileObjectId, project.getCompanyId())
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.FILE_NOT_FOUND));
        if (!file.belongsTo(project)) {
            throw new BusinessException(ProjectErrorCode.FILE_PROJECT_MISMATCH);
        }
        if (!file.isUploaded()) {
            throw new BusinessException(ProjectErrorCode.FILE_NOT_UPLOADED);
        }
        if (file.getFilePurpose() != (impact ? FilePurpose.IMPACT_WORKBOOK : FilePurpose.CONTRACT_DOCUMENT)) {
            throw new BusinessException(ProjectErrorCode.FILE_PURPOSE_MISMATCH);
        }
        if (impact && (!XLSX_MIME.equals(file.getMimeType()) || file.getSizeBytes() > MAX_WORKBOOK_BYTES)) {
            throw new BusinessException(ProjectErrorCode.FILE_TYPE_NOT_ALLOWED);
        }
        return file;
    }

    private FileObject getFileInProject(Project project, UUID fileObjectId, CurrentMember member) {
        return fileObjectRepository.findByFileObjectIdAndCompanyId(fileObjectId, member.companyId())
                .filter(file -> file.belongsTo(project))
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.FILE_NOT_FOUND));
    }
}
