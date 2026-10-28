package com.weave.changerequest.facade;

import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.util.Collection;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * B파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 changerequest의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.changerequest.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class ChangeRequestFacade {

    private final ReviewVersionRepository reviewVersionRepository;
    private final RequestItemRepository requestItemRepository;

    public ReviewContext getReviewContext(UUID reviewVersionId) {
        var review = reviewVersionRepository.findById(reviewVersionId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND, "검토 버전을 찾을 수 없습니다."));
        return new ReviewContext(review.getReviewVersionId(), review.getProjectId(), review.getBaselineId());
    }

    public void validateRequestItems(UUID reviewVersionId, Collection<UUID> requestItemIds) {
        long count = requestItemRepository.countByReviewVersionReviewVersionIdAndRequestItemIdIn(
                reviewVersionId, requestItemIds);
        if (count != requestItemIds.size()) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT, "검토 버전에 속하지 않은 요청 항목이 있습니다.");
        }
    }
}
