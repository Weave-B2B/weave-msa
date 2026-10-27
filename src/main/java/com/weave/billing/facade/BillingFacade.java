package com.weave.billing.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * F파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 billing의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.billing.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class BillingFacade {
}
