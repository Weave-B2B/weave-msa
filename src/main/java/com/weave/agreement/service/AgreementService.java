package com.weave.agreement.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * E. 고객 협의 및 최종 합의 — 유스케이스(비즈니스 로직)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AgreementService {
}
