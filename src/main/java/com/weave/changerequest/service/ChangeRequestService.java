package com.weave.changerequest.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * B. 변경 요청 접수 및 구조화 — 유스케이스(비즈니스 로직)
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChangeRequestService {
}
