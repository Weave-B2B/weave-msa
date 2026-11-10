package com.weave.changerequest.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * request_note — B파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "request_note")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RequestNote {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "request_note_id", nullable = false, updatable = false)
    private UUID requestNoteId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "change_request_id", nullable = false)
    private ChangeRequest changeRequest;

    // G파트 company_member는 UUID로만 참조한다.
    @Column(name = "company_member_id", nullable = false)
    private UUID companyMemberId;

    @Column(name = "body", nullable = false, columnDefinition = "text")
    private String body;

    @Column(name = "note_created_at", nullable = false)
    private OffsetDateTime noteCreatedAt;

    public static RequestNote create(
            ChangeRequest changeRequest,
            UUID companyMemberId,
            String body,
            OffsetDateTime createdAt
    ) {
        RequestNote note = new RequestNote();
        note.changeRequest = changeRequest;
        note.companyMemberId = companyMemberId;
        note.body = body;
        note.noteCreatedAt = createdAt;

        return note;
    }
}