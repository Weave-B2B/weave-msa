package com.weave.estimate.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * D. 영향 파악 및 내부 의사결정 — 유스케이스(비즈니스 로직)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EstimateService {
}
