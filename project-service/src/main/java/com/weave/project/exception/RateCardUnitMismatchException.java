package com.weave.project.exception;

import com.weave.global.exception.BusinessException;

/** Raised before a snapshot is written when its source cards use incompatible units. */
public class RateCardUnitMismatchException extends BusinessException {
    public RateCardUnitMismatchException(ProjectErrorCode code, String message) {
        super(code, message);
    }
}
