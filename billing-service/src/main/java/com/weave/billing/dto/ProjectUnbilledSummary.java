package com.weave.billing.dto;

import java.math.BigDecimal;

/** 프로젝트에서 통화별로 청구할 수 있는 잔액 요약이다. */
public record ProjectUnbilledSummary(String currency, BigDecimal amount, long billableCount) {
}
