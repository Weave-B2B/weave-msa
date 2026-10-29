package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

//request_attachment — B파트 소유 (ERD v0.6)
@Entity
@Table(
        name = "request_attachment",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_request_attachment_source_file",
                        columnNames = {"request_source_id", "file_object_id"}
                )
        }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RequestAttachment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "request_attachment_id", nullable = false, updatable = false)
    private UUID requestAttachmentId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_source_id", nullable = false)
    private RequestSource requestSource;

    // A파트 file_object는 UUID로만 참조한다.
    @Column(name = "file_object_id", nullable = false)
    private UUID fileObjectId;

    //원문과 파일의 연결 객체를 생성.
    //호출 전에 Service에서 파일의 프로젝트 소속과 업로드 완료 여부를 검증 필요.
    public static RequestAttachment create(
            RequestSource requestSource,
            UUID fileObjectId
    ) {
        RequestAttachment attachment = new RequestAttachment();
        attachment.requestSource = requestSource;
        attachment.fileObjectId = fileObjectId;

        return attachment;
    }
}