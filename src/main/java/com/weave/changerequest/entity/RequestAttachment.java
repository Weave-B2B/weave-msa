package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * request_attachment — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "request_attachment")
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

    // FK -> file_object (A파트 project) : 다른 파트는 ID로만 참조
    @Column(name = "file_object_id", nullable = false)
    private UUID fileObjectId;
}
