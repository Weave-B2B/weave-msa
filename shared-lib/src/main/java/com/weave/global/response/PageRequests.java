package com.weave.global.response;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

/** page/size 쿼리 값 확인 후 PageRequest 생성 (page ≥ 0, 1 ≤ size ≤ 100) */
public final class PageRequests {

    public static final int MAX_SIZE = 100;

    private PageRequests() {
    }

    public static PageRequest of(int page, int size, Sort sort) {
        if (page < 0) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "page: 0 이상이어야 합니다.");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "size: 1 이상 " + MAX_SIZE + " 이하여야 합니다.");
        }
        return PageRequest.of(page, size, sort);
    }
}
