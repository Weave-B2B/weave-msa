package com.weave.scope.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * C. 합의 근거 검색 및 범위 판단 — 유스케이스(비즈니스 로직)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ScopeService {
}
