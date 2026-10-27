package com.weave.estimate.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * D파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 estimate의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.estimate.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class EstimateFacade {
}
