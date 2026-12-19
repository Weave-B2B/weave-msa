package com.weave.run.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.estimate.calc.ScheduleCalculator;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult;
import com.weave.estimate.facade.EstimateFacade;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class PmEstimateSyncSupportTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    @DisplayName("refreshDocuments: LLM 호출 없이 이메일·변경합의서 초안의 공수·금액·일정 영역만 최신 값으로 갱신하고 인사말과 내부원가 차단을 유지한다")
    void refreshDocumentsUpdatesNumbersAndPreservesProseWithoutInternalCost() {
        ObjectNode output = mapper.createObjectNode();
        ArrayNode estimates = output.putArray("estimates");
        ObjectNode est = estimates.addObject();
        est.putObject("totals").put("price", 660000);
        ArrayNode lines = est.putArray("lines");
        lines.addObject()
                .put("task", "엑셀 다운로드 서버 기능")
                .put("role", "BE")
                .put("md", 2.0)
                .put("billable", true)
                .put("assumption", "기존 검색 조건 재사용\n[공수 내역] 합계 16h");
        lines.addObject()
                .put("task", "추가 QA 점검")
                .put("role", "QA")
                .put("md", 0.5)
                .put("billable", false)
                .put("assumption", "내부 검증용");

        ObjectNode pricing = output.putObject("pricing");
        pricing.put("total_md", "2.5")
                .put("labor_price", 660000)
                .put("expense_billable", 0)
                .put("separate_amount", 0)
                .put("discount_amount", 60000)
                .put("surcharge_amount", 0)
                .put("contingency_amount", 0)
                .put("supply_amount", 600000)
                .put("vat_amount", 0)
                .put("total_with_vat", 600000)
                .put("provisional", true);

        ObjectNode sd = output.putObject("schedule_detail");
        sd.put("assumed_full_time", true);
        sd.putObject("work_business_days_by_role").put("BE", 2).put("QA", 1);

        ObjectNode docs = output.putObject("documents");
        docs.putObject("email")
                .put("impact_result_id", "old-res")
                .put("body", """
                        안녕하세요, 담당자님!

                        기존 인사말입니다.

                        2. 예상 작업 및 공수 (잠정)
                        - [BE] 옛 작업: 1 MD

                        3. 예상 견적 및 일정
                        - 총 예상 공수: 1 MD
                        - 공급가액: 330,000원 (VAT 별도)

                        4. 산정 전제 및 요청 조건
                        - BE: 기존 검색 조건 재사용

                        ※ 위 내용은 고객 협의 전 잠정 검토안입니다.

                        검토 후 회신 부탁드립니다.""");

        docs.putObject("agreement")
                .put("impact_result_id", "old-res")
                .put("body", """
                        # 변경합의서 초안

                        ## 변경 검토 내용

                        고객 협의 전 초안 · PM 최종 검토 대상
                        예상 작업·공수·고객 제안 금액 (잠정)
                        - 옛 작업: 1 MD (가정: 옛 가정)
                        - 판매 제안가: 330,000원 (VAT 별도)

                        조건: 2026년 12월 30일 희망

                        ## 추가 협의 사항
                        적용일: 미정""");

        PmEstimateSyncSupport.refreshDocuments(output, "agent3-pm-new", mapper);

        String emailBody = output.path("documents").path("email").path("body").asText();
        assertThat(output.path("documents").path("email").path("impact_result_id").asText()).isEqualTo("agent3-pm-new");
        assertThat(emailBody).contains("안녕하세요, 담당자님!");
        assertThat(emailBody).contains("검토 후 회신 부탁드립니다.");
        assertThat(emailBody).contains("- [BE] 엑셀 다운로드 서버 기능: 2 MD");
        assertThat(emailBody).contains("- [QA] 추가 QA 점검: 0.5 MD (비청구)");
        assertThat(emailBody).contains("- 할인: -60,000원");
        assertThat(emailBody).contains("- 공급가액: 600,000원 (VAT 별도)");
        assertThat(emailBody).contains("- 부가세: 0원 / 합계: 600,000원 (VAT 포함)");
        assertThat(emailBody).doesNotContain("옛 작업");
        assertThat(emailBody).doesNotContain("원가");
        assertThat(emailBody).doesNotContain("마진");

        String agreementBody = output.path("documents").path("agreement").path("body").asText();
        assertThat(output.path("documents").path("agreement").path("impact_result_id").asText()).isEqualTo("agent3-pm-new");
        assertThat(agreementBody).contains("- 엑셀 다운로드 서버 기능: 2 MD (가정: 기존 검색 조건 재사용)");
        assertThat(agreementBody).doesNotContain("[공수 내역]");
        assertThat(agreementBody).contains("- 공급가액: 600,000원 (VAT 별도)");
        assertThat(agreementBody).contains("조건: 2026년 12월 30일 희망");
        assertThat(agreementBody).contains("## 추가 협의 사항");
    }

    @Test
    @DisplayName("recalculatePlanDetail: 기존 일정 스냅샷과 schedule_hint를 기반으로 LLM 없이 ScheduleCalculator로 완료일·영업일 영향을 재계산한다")
    void recalculatePlanDetailRecomputesScheduleDeterministically() throws Exception {
        EstimateFacade estimateFacade = Mockito.mock(EstimateFacade.class);
        given(estimateFacade.calculateSchedule(any(ScheduleCalculationRequest.class))).willAnswer(inv -> {
            ScheduleCalculationRequest req = inv.getArgument(0);
            ScheduleCalculationResult res = ScheduleCalculator.calculate(req);
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("inputs", req);
            return new ScheduleCalculationResult(
                    res.formulaVersion(), res.startDate(), res.plannedEnd(), res.baseline(), res.changed(),
                    res.changeStartDate(), res.estimatedEndDate(), res.impactBusinessDays(),
                    res.impactVsBaselineBusinessDays(), res.changeHours(), res.assumptions(), snapshot);
        });

        String initialJson = """
                {
                  "start_date": "2026-12-01",
                  "planned_end": "2026-12-04",
                  "workdays": [1, 2, 3, 4, 5],
                  "exceptions": [],
                  "people": [{"id": "김개발", "daily_hours": 8}],
                  "baseline_tasks": [{"id": "기존작업", "person": "김개발", "hours": 16, "predecessors": []}],
                  "change": {
                    "added": [{"id": "E1L1", "person": "김개발", "hours": 8, "predecessors": ["기존작업"], "successors": []}],
                    "extended": [],
                    "change_hours": 8
                  }
                }
                """;
        ScheduleCalculationRequest initialReq = mapper.readValue(initialJson, ScheduleCalculationRequest.class);
        ScheduleCalculationResult initialPlan = ScheduleCalculator.calculate(initialReq);
        Map<String, Object> initSnapshot = Map.of("inputs", initialReq);
        ScheduleCalculationResult initialPlanWithSnap = new ScheduleCalculationResult(
                initialPlan.formulaVersion(), initialPlan.startDate(), initialPlan.plannedEnd(), initialPlan.baseline(),
                initialPlan.changed(), initialPlan.changeStartDate(), initialPlan.estimatedEndDate(),
                initialPlan.impactBusinessDays(), initialPlan.impactVsBaselineBusinessDays(),
                initialPlan.changeHours(), initialPlan.assumptions(), initSnapshot);

        ObjectNode output = mapper.createObjectNode();
        ObjectNode est = output.putArray("estimates").addObject();
        ObjectNode line = est.putArray("lines").addObject()
                .put("task", "신규 기능")
                .put("role", "BE")
                .put("md", 2.0);
        line.putObject("schedule_hint").put("assignee", "김개발").putArray("after").add("기존작업");

        ObjectNode pricing = output.putObject("pricing").put("hours_per_md", "8");
        ObjectNode pd = output.putObject("plan_detail");
        pd.put("formula_version", "schedule-v1");
        pd.set("plan", mapper.valueToTree(initialPlanWithSnap));
        pd.putArray("assumptions").add("WBS 기준");

        PmEstimateSyncSupport.recalculatePlanDetail(output, pricing, estimateFacade, mapper);

        assertThat(output.path("plan_detail").path("plan").isObject()).isTrue();
        assertThat(output.path("plan_detail").path("unavailable_reason").isNull()).isTrue();
        assertThat(output.path("plan_detail").path("plan").path("change_hours").asText()).isEqualTo("16");
        // 기존 2일(12/1~12/2) + 신규 2일(12/3~12/4) -> 12/4 완료, planned_end(12/4) 대비 지연 0일
        assertThat(output.path("plan_detail").path("plan").path("estimated_end_date").asText()).isEqualTo("2026-12-04");

        // 담당자 힌트가 없는 새 과업 행이 추가되면 안전하게 미산정 상태로 전환한다.
        est.withArray("lines").addObject().put("task", "추가 과업").put("role", "QA").put("md", 1.0);
        PmEstimateSyncSupport.recalculatePlanDetail(output, pricing, estimateFacade, mapper);
        assertThat(output.path("plan_detail").path("plan").isNull()).isTrue();
        assertThat(output.path("plan_detail").path("unassigned").get(0).asText()).contains("추가 과업");
    }

    @Test
    @DisplayName("refreshDocuments: 산정 줄이 모두 비청구(무상 지원)면 금액 대신 무상 지원 안내와 제목으로 바꾸고, 청구로 돌리면 원래 문구로 되돌린다")
    void refreshDocumentsSwitchesToFreeSupportWording() {
        ObjectNode output = mapper.createObjectNode();
        ObjectNode est = output.putArray("estimates").addObject();
        est.putObject("totals").put("price", 0);
        ObjectNode line = est.putArray("lines").addObject()
                .put("task", "엑셀 다운로드").put("role", "BE").put("md", 1.0).put("billable", false).put("assumption", "");
        output.putObject("pricing").put("total_md", "1").put("labor_price", 0).put("supply_amount", 0)
                .put("vat_amount", 0).put("total_with_vat", 0).put("discount_amount", 0).put("contingency_amount", 0);

        String body = String.join("\n",
                "안녕하세요. 견적을 검토해 주세요.",
                "",
                "1. 요청 사항 및 범위 검토",
                "- 엑셀 다운로드 추가",
                "",
                "2. 예상 작업 및 공수 (잠정)",
                "- [BE] 엑셀 다운로드: 1 MD",
                "3. 예상 견적 및 일정",
                "- 인건비 견적: 330,000원",
                "",
                "5. 고객 확인 및 협의 사항",
                "- 적용일, 검수 기준 및 지급 조건은 별도 협의가 필요합니다.",
                "",
                "※ 위 내용은 고객 협의 전 잠정 검토안입니다. 추가 작업·금액·일정은 양측의 정식 변경합의 전까지 확정되지 않으며, 본 메일 초안은 합의·서명·발송 기록이 아닙니다.",
                "",
                "검토 후 회신 부탁드립니다. 감사합니다.");
        ObjectNode documents = output.putObject("documents");
        documents.putObject("email").put("subject", PmEstimateSyncSupport.DEFAULT_EMAIL_SUBJECT).put("body", body);

        PmEstimateSyncSupport.refreshDocuments(output, "agent3-pm-new", mapper);
        String free = documents.path("email").path("body").asText();
        assertThat(documents.path("email").path("subject").asText()).isEqualTo(PmEstimateSyncSupport.FREE_SUPPORT_SUBJECT);
        assertThat(free).contains("추가 비용 없이 지원합니다", "적용일과 검수 기준은 별도 협의가 필요합니다.",
                "작업 범위와 일정은 양측 확인 전까지 확정되지 않으며");
        assertThat(free).doesNotContain("인건비 견적", "지급 조건", "추가 작업·금액·일정은", "견적을 검토해 주세요");
        assertThat(free).startsWith(PmEstimateSyncSupport.FREE_SUPPORT_INTRO).endsWith(PmEstimateSyncSupport.FREE_SUPPORT_CLOSING);

        line.put("billable", true);
        PmEstimateSyncSupport.refreshDocuments(output, "agent3-pm-new", mapper);
        String paid = documents.path("email").path("body").asText();
        assertThat(documents.path("email").path("subject").asText()).isEqualTo(PmEstimateSyncSupport.DEFAULT_EMAIL_SUBJECT);
        assertThat(paid).contains("지급 조건은 별도 협의", "추가 작업·금액·일정은").doesNotContain("추가 비용 없이");
        assertThat(paid).startsWith("안녕하세요. 견적을 검토해 주세요.").endsWith("검토 후 회신 부탁드립니다. 감사합니다.");
        assertThat(documents.path("email").has("paid_intro")).isFalse();
    }

    @Test
    @DisplayName("refreshDocuments: 협의 메일이 아닌 문의 답장 제목은 바꾸지 않는다")
    void refreshDocumentsKeepsInquirySubject() {
        ObjectNode output = mapper.createObjectNode();
        output.putArray("estimates");
        output.putObject("documents").putObject("email").put("subject", "문의하신 내용 확인 결과 안내").put("body", "안녕하세요.");
        PmEstimateSyncSupport.refreshDocuments(output, "agent3-pm-new", mapper);
        assertThat(output.path("documents").path("email").path("subject").asText()).isEqualTo("문의하신 내용 확인 결과 안내");
    }
}
