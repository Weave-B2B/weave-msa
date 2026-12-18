package com.weave.changerequest.dto;

import java.util.Locale;
import java.util.Set;

/**
 * 요청 항목의 item_type(무엇에 관한 항목인지)·intent(고객이 원하는 행위) 규칙 (#127, AI #183).
 * 범위 판정 대상은 AI schema.is_scope_target과 같은 규칙을 쓴다.
 * intent가 없는 행은 이전 기준으로 분석된 항목이다: 일정·조건·의존이 아니면 대상, question은 판단이 기록된 경우에만 대상.
 */
public final class ItemIntents {

    public static final String FUNCTION = "function";
    public static final String QUESTION = "question";
    /** 저장 값 검증용 (AI Intent와 같은 값. constraint는 이전 형식) */
    public static final String PATTERN = "change_request|confirmation|defect|issue_report|status_check"
            + "|estimate_request|estimate_only|inform|schedule|constraint";

    static final Set<String> NON_SCOPE_TYPES = Set.of("constraint", "deadline", "dependency");
    static final Set<String> SCOPE_INTENTS = Set.of("change_request", "confirmation", "defect", "issue_report");

    private ItemIntents() {
    }

    /** 사람이 추가·유형을 바꾼 항목의 기본 intent. function은 변경 요청, 일정·조건·의존은 알림, 그 외(question)는 없음 */
    public static String defaultIntent(String itemType) {
        String type = normalize(itemType);
        if (FUNCTION.equals(type)) {
            return "change_request";
        }
        return NON_SCOPE_TYPES.contains(type) ? "inform" : null;
    }

    /** 범위 판정(AI ②·담당자 판단) 대상인지. intent 없는 question은 판단 기록 여부로 정하므로 여기서는 false */
    public static boolean isScopeTarget(String itemType, String intent) {
        String type = normalize(itemType);
        if (NON_SCOPE_TYPES.contains(type)) {
            return false;
        }
        if (intent == null || intent.isBlank()) {
            return !QUESTION.equals(type);   // 이전 기준: 일정·조건·의존·question이 아니면 대상
        }
        return SCOPE_INTENTS.contains(intent.trim().toLowerCase(Locale.ROOT));
    }

    /** PM이 회신 내용을 줘야 하는 의도 (AI todos.reply_label과 같은 규칙, #147) */
    static final Set<String> REPLY_INTENTS = Set.of("status_check", "schedule", "estimate_only");

    /**
     * 고객 답장에 PM 회신이 필요한 항목인지: 진행 현황·일정 조율·가격 문의, 범위 판정 대상이 아닌 확인문의(일정·의존 대상).
     * 범위 판정 대상이 없어도 이런 항목이 있으면 답장을 만들기 위해 오케스트레이션을 시작한다.
     */
    public static boolean needsReply(String itemType, String intent) {
        String value = intent == null ? "" : intent.trim().toLowerCase(Locale.ROOT);
        if (REPLY_INTENTS.contains(value)) {
            return true;
        }
        return "confirmation".equals(value) && !isScopeTarget(itemType, intent);
    }

    /** AI ② 입력 items로 보낼 항목인지. intent 없는 이전 항목은 function만 보낸다(기존 C-01 동작) */
    public static boolean isAnalysisTarget(String itemType, String intent) {
        if (intent == null || intent.isBlank()) {
            return FUNCTION.equals(normalize(itemType));
        }
        return isScopeTarget(itemType, intent);
    }

    /** 이전 기준으로 분석된 question 항목 (intent 없음). 담당자 판단이 기록된 경우에만 판정 대상 */
    public static boolean isLegacyQuestion(String itemType, String intent) {
        return QUESTION.equals(normalize(itemType)) && (intent == null || intent.isBlank());
    }

    private static String normalize(String itemType) {
        return itemType == null ? "" : itemType.trim().toLowerCase(Locale.ROOT);
    }
}
