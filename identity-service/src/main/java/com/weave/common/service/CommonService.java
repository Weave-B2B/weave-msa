package com.weave.common.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * G. 공통 (인증·회사/구성원·감사·AI 분석 상태) — 유스케이스(비즈니스 로직)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CommonService {
}
