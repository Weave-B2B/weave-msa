package com.weave.changerequest.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record UpdateChangeRequestRequest(

        @Size(max = 500)
        String title,

        @Size(max = 30)
        String priority,

        UUID assigneeMemberId,

        boolean unassignAssignee
) {

    @AssertTrue(message = "수정할 값을 하나 이상 입력해야 합니다.")
    public boolean isChangeRequested() {
        return title != null
                || priority != null
                || assigneeMemberId != null
                || unassignAssignee;
    }

    @AssertTrue(message = "제목은 공백일 수 없습니다.")
    public boolean isTitleValid() {
        return title == null || !title.isBlank();
    }

    @AssertTrue(message = "우선순위는 공백일 수 없습니다.")
    public boolean isPriorityValid() {
        return priority == null || !priority.isBlank();
    }

    @AssertTrue(message = "담당자 지정과 배정 해제를 동시에 요청할 수 없습니다.")
    public boolean isAssignmentValid() {
        return !unassignAssignee || assigneeMemberId == null;
    }
}