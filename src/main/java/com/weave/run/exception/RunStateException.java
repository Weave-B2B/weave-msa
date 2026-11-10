package com.weave.run.exception;

import com.weave.global.exception.BusinessException;
import lombok.Getter;

/** state_revision 충돌일 때만 expected/actual을 담는다. AI Server가 재조회 없이 현재 revision을 알 수 있게 한다. */
@Getter
public class RunStateException extends BusinessException {

    private final Long expectedStateRevision;
    private final Long actualStateRevision;

    public RunStateException(RunErrorCode errorCode, String message) {
        this(errorCode, message, null, null);
    }

    public RunStateException(RunErrorCode errorCode, String message, Long expected, Long actual) {
        super(errorCode, message);
        this.expectedStateRevision = expected;
        this.actualStateRevision = actual;
    }
}
