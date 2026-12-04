package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.global.storage.ObjectStorage;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.FileObject;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.ContractType;
import com.weave.project.entity.enums.DocumentSubtype;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.repository.FileObjectRepository;
import com.weave.project.repository.ProjectRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class MailAttachmentServiceTest {

    private final ProjectRepository projectRepository = mock(ProjectRepository.class);
    private final FileObjectRepository fileObjectRepository = mock(FileObjectRepository.class);
    private final DocumentRepository documentRepository = mock(DocumentRepository.class);
    private final DocumentVersionRepository documentVersionRepository = mock(DocumentVersionRepository.class);
    private final DocumentService documentService = mock(DocumentService.class);
    private final ObjectStorage objectStorage = mock(ObjectStorage.class);
    private final MailAttachmentService service = new MailAttachmentService(projectRepository, fileObjectRepository,
            documentRepository, documentVersionRepository, documentService, objectStorage);
    private final UUID member = UUID.randomUUID();
    private Project project;

    @BeforeEach
    void setUp() {
        project = Project.create(UUID.randomUUID(), "모노마켓", "모노마켓 구축", ContractType.FIXED_PRICE, null, null,
                "KRW", member);
        ReflectionTestUtils.setField(project, "projectId", UUID.randomUUID());
        when(projectRepository.findByProjectIdForUpdate(project.getProjectId())).thenReturn(Optional.of(project));
        when(fileObjectRepository.save(any(FileObject.class))).thenAnswer(invocation -> {
            FileObject saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "fileObjectId", UUID.randomUUID());
            return saved;
        });
        when(documentRepository.save(any(Document.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(documentService.issueDocumentCode(project, DocumentType.OTHER)).thenReturn("DOC-003");
    }

    @Test
    void 형식과_관계없이_고객_전달_자료로_저장만_하고_색인은_요청하지_않는다() {
        when(documentVersionRepository.findSameFileInProject(eq(project), anyString())).thenReturn(List.of());

        UUID fileId = service.store(project.getProjectId(), member, "고객요청_1028.eml", "message/rfc822",
                "From: a".getBytes());

        verify(objectStorage).putObject(anyString(), any(), eq("message/rfc822"));
        ArgumentCaptor<FileObject> file = ArgumentCaptor.forClass(FileObject.class);
        verify(fileObjectRepository).save(file.capture());
        assertThat(file.getValue().getFileObjectId()).isEqualTo(fileId);
        assertThat(file.getValue().isUploaded()).isTrue();
        ArgumentCaptor<Document> document = ArgumentCaptor.forClass(Document.class);
        verify(documentRepository).save(document.capture());
        assertThat(document.getValue().getDocumentTitle()).isEqualTo("고객요청_1028.eml");
        assertThat(document.getValue().getDocumentSubtype()).isEqualTo(DocumentSubtype.CUSTOMER_MATERIAL);
        assertThat(document.getValue().getDocumentCode()).isEqualTo("DOC-003");
        ArgumentCaptor<DocumentVersion> version = ArgumentCaptor.forClass(DocumentVersion.class);
        verify(documentVersionRepository).save(version.capture());
        assertThat(version.getValue().getExtractionStatus()).isEqualTo(ProcessingStatus.STORED);
        assertThat(version.getValue().getExtractionRequestId()).isNull();
    }

    @Test
    void 같은_내용의_파일이_문서함에_있으면_새로_저장하지_않고_그_파일을_쓴다() {
        FileObject existing = mock(FileObject.class);
        UUID existingId = UUID.randomUUID();
        when(existing.getFileObjectId()).thenReturn(existingId);
        DocumentVersion version = mock(DocumentVersion.class);
        when(version.getFileObject()).thenReturn(existing);
        when(documentVersionRepository.findSameFileInProject(eq(project), anyString())).thenReturn(List.of(version));

        assertThat(service.store(project.getProjectId(), member, "요청.pdf", "application/pdf", new byte[] {1}))
                .isEqualTo(existingId);
        verify(objectStorage, never()).putObject(any(), any(), any());
        verify(documentRepository, never()).save(any());
    }
}
