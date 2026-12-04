package com.weave.project.service;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.storage.ObjectStorage;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.DocumentSubtype;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.FilePurpose;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.FileObjectRepository;
import com.weave.project.repository.ProjectRepository;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 자동 수집한 메일의 첨부파일을 문서함(기타·참고 > 고객 전달 자료)에 저장한다 (#62).
 * 형식 제한 없이 저장만 하고 색인은 요청하지 않는다. 같은 내용의 파일이 이미 문서함에 있으면 그 파일을 쓴다.
 */
@Service
@RequiredArgsConstructor
public class MailAttachmentService {

    /** Gmail 첨부 한도 */
    public static final long MAX_BYTES = 25L * 1024 * 1024;
    static final String DEFAULT_MIME = "application/octet-stream";

    private final ProjectRepository projectRepository;
    private final FileObjectRepository fileObjectRepository;
    private final DocumentRepository documentRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final DocumentService documentService;
    private final ObjectStorage objectStorage;

    /** 저장한(또는 이미 있던) 파일 ID */
    @Transactional
    public UUID store(UUID projectId, UUID createdBy, String filename, String mimeType, byte[] content) {
        if (content == null || content.length == 0 || content.length > MAX_BYTES
                || filename == null || filename.isBlank()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "저장할 수 없는 첨부파일입니다.");
        }
        Project project = projectRepository.findByProjectIdForUpdate(projectId)
                .orElseThrow(() -> new BusinessException(ProjectErrorCode.NOT_FOUND));
        String sha256 = sha256(content);
        var same = documentVersionRepository.findSameFileInProject(project, sha256);
        if (!same.isEmpty()) {
            return same.get(0).getFileObject().getFileObjectId();
        }

        String name = truncate(filename.strip(), 500);
        String mime = mimeType == null || mimeType.isBlank() ? DEFAULT_MIME : truncate(mimeType.strip(), 100);
        String objectKey = project.getCompanyId() + "/" + project.getProjectId() + "/" + UUID.randomUUID();
        objectStorage.putObject(objectKey, content, mime);
        FileObject file = FileObject.createPending(project.getCompanyId(), project, objectKey, name, mime,
                content.length, sha256, FilePurpose.CONTRACT_DOCUMENT, createdBy);
        file.markUploaded();
        fileObjectRepository.save(file);

        Document document = documentRepository.save(Document.create(project, name, DocumentType.OTHER,
                DocumentSubtype.CUSTOMER_MATERIAL, documentService.issueDocumentCode(project, DocumentType.OTHER),
                createdBy));
        documentVersionRepository.save(DocumentVersion.createStored(document, file, "메일 첨부 자동 저장", createdBy));
        return file.getFileObjectId();
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
