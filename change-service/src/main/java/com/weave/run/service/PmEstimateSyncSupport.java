package com.weave.run.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.estimate.dto.ScheduleDtos.AddedTaskInput;
import com.weave.estimate.dto.ScheduleDtos.ChangeInput;
import com.weave.estimate.dto.ScheduleDtos.ExtendedTaskInput;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest;
import com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult;
import com.weave.estimate.facade.EstimateFacade;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * PM 수정(공수·직군·청구방식·상업 조건) 시 LLM 호출 없이 코드만으로
 * 엑셀 기반 일정(plan_detail)과 고객 문서 초안(documents)의 수치·일정 영역을 즉시 동기화한다.
 */
final class PmEstimateSyncSupport {

    private static final String BREAKDOWN_MARK = "[공수 내역]";
    private static final Pattern INTERNAL_TAG_PATTERN =
            Pattern.compile("\\s*\\[(?:테스트 공수 기준|작업 유형별 임시 기준)[^\\]]*\\]");

    private PmEstimateSyncSupport() {
    }

    static void recalculatePlanDetail(
            ObjectNode output,
            JsonNode pricingNode,
            EstimateFacade estimateFacade,
            ObjectMapper mapper
    ) {
        JsonNode oldPlanDetail = output.path("plan_detail");
        if (!oldPlanDetail.isObject()) return;
        JsonNode snapshotInputs = oldPlanDetail.path("plan").path("snapshot").path("inputs");
        if (!snapshotInputs.isObject()) {
            if (oldPlanDetail.path("plan").isObject()) {
                setPlanUnavailable(output, oldPlanDetail, mapper,
                        "PM 공수 수정 후 일정은 다시 계산해야 합니다. 영향 산정을 재실행해주세요.",
                        List.of());
            }
            return;
        }

        try {
            ScheduleCalculationRequest prevReq = mapper.treeToValue(snapshotInputs, ScheduleCalculationRequest.class);
            BigDecimal hoursPerMd = pricingNode != null && pricingNode.hasNonNull("hours_per_md")
                    ? new BigDecimal(pricingNode.path("hours_per_md").asText())
                    : BigDecimal.valueOf(8);

            Map<String, AddedTaskInput> prevAdded = new LinkedHashMap<>();
            if (prevReq.change() != null && prevReq.change().added() != null) {
                for (AddedTaskInput item : prevReq.change().added()) {
                    prevAdded.put(item.id(), item);
                }
            }

            List<AddedTaskInput> added = new ArrayList<>();
            Map<String, BigDecimal> extendedHours = new LinkedHashMap<>();
            List<String> unassigned = new ArrayList<>();
            BigDecimal totalChangeHours = BigDecimal.ZERO;

            JsonNode estimates = output.path("estimates");
            for (int n = 0; n < estimates.size(); n++) {
                JsonNode lines = estimates.get(n).path("lines");
                for (int m = 0; m < lines.size(); m++) {
                    JsonNode line = lines.get(m);
                    BigDecimal md = line.path("md").decimalValue();
                    if (md.signum() == 0) continue;

                    String key = "E" + (n + 1) + "L" + (m + 1);
                    BigDecimal hours = md.multiply(hoursPerMd).stripTrailingZeros();
                    totalChangeHours = totalChangeHours.add(hours);

                    JsonNode hint = line.path("schedule_hint");
                    String extendsTask = hint.isObject() ? hint.path("extends_task").asText("") : "";
                    String assignee = hint.isObject() ? hint.path("assignee").asText("") : "";
                    if (!extendsTask.isBlank()) {
                        extendedHours.merge(extendsTask, hours, BigDecimal::add);
                    } else if (!assignee.isBlank()) {
                        added.add(new AddedTaskInput(
                                key, assignee, hours,
                                stringList(hint.path("after")),
                                stringList(hint.path("before"))
                        ));
                    } else if (prevAdded.containsKey(key)) {
                        AddedTaskInput prior = prevAdded.get(key);
                        added.add(new AddedTaskInput(key, prior.person(), hours, prior.predecessors(), prior.successors()));
                    } else {
                        unassigned.add(line.path("task").asText("과업") + "(" + line.path("role").asText("") + "): 담당자 미지정");
                    }
                }
            }

            if (!unassigned.isEmpty()) {
                setPlanUnavailable(output, oldPlanDetail, mapper,
                        "추가·수정된 과업의 담당자·선행 작업 확인이 필요합니다. 영향 산정을 재실행해주세요.",
                        unassigned);
                return;
            }

            List<ExtendedTaskInput> extended = extendedHours.entrySet().stream()
                    .map(e -> new ExtendedTaskInput(e.getKey(), e.getValue()))
                    .toList();
            ScheduleCalculationRequest nextReq = new ScheduleCalculationRequest(
                    prevReq.startDate(), prevReq.plannedEnd(), prevReq.workdays(),
                    prevReq.exceptions(), prevReq.people(), prevReq.baselineTasks(),
                    new ChangeInput(added, extended, totalChangeHours.stripTrailingZeros())
            );
            ScheduleCalculationResult result = estimateFacade.calculateSchedule(nextReq);
            if (result == null) return;

            ObjectNode nextPlanDetail = mapper.createObjectNode();
            nextPlanDetail.put("formula_version", "schedule-v1");
            nextPlanDetail.set("plan", mapper.valueToTree(result));
            nextPlanDetail.putNull("unavailable_reason");
            nextPlanDetail.putArray("unassigned");
            nextPlanDetail.set("assumptions", oldPlanDetail.path("assumptions").isArray()
                    ? oldPlanDetail.path("assumptions").deepCopy()
                    : mapper.createArrayNode());
            output.set("plan_detail", nextPlanDetail);
        } catch (Exception e) {
            setPlanUnavailable(output, oldPlanDetail, mapper,
                    "PM 수정 후 일정 계산을 갱신하지 못했습니다. 영향 산정을 재실행해주세요.",
                    List.of());
        }
    }

    static void refreshDocuments(ObjectNode output, String newResultId, ObjectMapper mapper) {
        JsonNode docsNode = output.path("documents");
        if (!(docsNode instanceof ObjectNode docs) || docs.isEmpty()) return;

        if (docs.path("email") instanceof ObjectNode emailNode) {
            if (emailNode.has("impact_result_id")) {
                emailNode.put("impact_result_id", newResultId);
            }
            String body = emailNode.path("body").asText("");
            String updated = swapSupportProse(emailNode, refreshEmailBody(body, output), isFreeSupport(output));
            if (!updated.equals(body)) {
                emailNode.put("body", updated);
            }
            // 제목도 ai-agent와 같은 규칙: 산정 줄이 모두 비청구면 무상 지원 안내 (#231)
            // 문의 답장(결함·범위 확인 등 #231) 제목은 건드리지 않는다
            String subject = emailNode.path("subject").asText("");
            if (DEFAULT_EMAIL_SUBJECT.equals(subject) || FREE_SUPPORT_SUBJECT.equals(subject)) {
                emailNode.put("subject", isFreeSupport(output) ? FREE_SUPPORT_SUBJECT : DEFAULT_EMAIL_SUBJECT);
            }
        }

        if (docs.path("agreement") instanceof ObjectNode agreementNode) {
            if (agreementNode.has("impact_result_id")) {
                agreementNode.put("impact_result_id", newResultId);
            }
            String body = agreementNode.path("body").asText("");
            String updated = refreshAgreementBody(body, output);
            if (!updated.equals(body)) {
                agreementNode.put("body", updated);
            }
        }
    }

    static final String FREE_SUPPORT_SUBJECT = "변경 요청 지원 안내";
    static final String DEFAULT_EMAIL_SUBJECT = "변경 요청 검토 및 협의 안내";
    private static final String PAID_TERMS = "- 적용일, 검수 기준 및 지급 조건은 별도 협의가 필요합니다.";
    private static final String FREE_TERMS = "- 적용일과 검수 기준은 별도 협의가 필요합니다.";
    private static final String PAID_NOTICE = "추가 작업·금액·일정은 양측의 정식 변경합의 전까지 확정되지 않으며";
    private static final String FREE_NOTICE = "작업 범위와 일정은 양측 확인 전까지 확정되지 않으며";

    // 무상 지원 메일의 고정 인사·마무리 (ai-agent FREE_SUPPORT_INTRO/CLOSING과 같은 문구)
    static final String FREE_SUPPORT_INTRO = "안녕하세요, 담당자님.\n\n보내주신 변경 요청은 잘 받아보았습니다.\n"
            + "검토 결과, 이번 요청은 추가 비용 없이 지원해 드리고자 아래와 같이 안내드립니다.";
    static final String FREE_SUPPORT_CLOSING = "작업 범위와 일정에 대해 확인하실 사항이 있으시면 편하게 회신 부탁드립니다.\n\n감사합니다.";
    private static final String FACTS_START = "1. 요청 사항 및 범위 검토";
    private static final String FACTS_END = "본 메일 초안은 합의·서명·발송 기록이 아닙니다.";

    /**
     * 무상 지원이면 AI 인사·마무리 문장을 고정 문구로 바꾸고 원래 문장은 email 노드에 보관한다.
     * 다시 청구로 돌리면 보관한 문장으로 되돌린다. 사실 영역을 못 찾으면 그대로 둔다
     */
    static String swapSupportProse(ObjectNode emailNode, String body, boolean free) {
        if (body == null || body.isBlank()) return body;
        int start = body.indexOf(FACTS_START);
        int endAt = body.indexOf(FACTS_END, Math.max(start, 0));
        if (start < 0 || endAt < 0) return body;
        int end = endAt + FACTS_END.length();
        String intro = body.substring(0, start).strip();
        String closing = body.substring(end).strip();
        String facts = body.substring(start, end);
        if (free) {
            if (FREE_SUPPORT_INTRO.equals(intro) && FREE_SUPPORT_CLOSING.equals(closing)) return body;
            emailNode.put("paid_intro", intro);
            emailNode.put("paid_closing", closing);
            return FREE_SUPPORT_INTRO + "\n\n" + facts + "\n\n" + FREE_SUPPORT_CLOSING;
        }
        if (!emailNode.has("paid_intro") || !FREE_SUPPORT_INTRO.equals(intro)) return body;
        String restored = emailNode.path("paid_intro").asText("") + "\n\n" + facts + "\n\n" + emailNode.path("paid_closing").asText("");
        emailNode.remove("paid_intro");
        emailNode.remove("paid_closing");
        return restored;
    }

    /** 산정 줄이 있고 모두 비청구면 무상 지원 (ai-agent is_free_support와 같다) */
    static boolean isFreeSupport(JsonNode output) {
        boolean any = false;
        for (JsonNode estimate : output.path("estimates")) {
            for (JsonNode line : estimate.path("lines")) {
                any = true;
                if (line.path("billable").asBoolean(true)) return false;
            }
        }
        return any;
    }

    static String refreshEmailBody(String body, JsonNode output) {
        if (body == null || body.isBlank()) return body;
        boolean free = isFreeSupport(output);
        body = free ? body.replace(PAID_TERMS, FREE_TERMS).replace(PAID_NOTICE, FREE_NOTICE)
                : body.replace(FREE_TERMS, PAID_TERMS).replace(FREE_NOTICE, PAID_NOTICE);
        int sec2 = body.indexOf("2. 예상 작업 및 공수");
        int sec3 = body.indexOf("\n3. 예상 견적 및 일정", sec2);
        if (sec2 < 0 || sec3 < 0) return body;

        int afterSec3 = findFirstIndex(body, sec3 + 1,
                "\n\n4. 산정 전제 및 요청 조건",
                "\n\n5. 고객 확인 및 협의 사항",
                "\n\n※ 위 내용은 고객 협의 전 잠정 검토안입니다.");
        if (afterSec3 < 0) return body;

        String rebuilt = buildEmailEffortSection(output) + "\n\n" + buildEmailPricingSection(output);
        return body.substring(0, sec2) + rebuilt + body.substring(afterSec3);
    }

    static String refreshAgreementBody(String body, JsonNode output) {
        if (body == null || body.isBlank()) return body;
        int start = body.indexOf("예상 작업·공수·고객 제안 금액 (잠정)");
        if (start < 0) return body;

        int end = findFirstIndex(body, start + 1,
                "\n조건:",
                "\n고객 확인 사항",
                "\n적용일·검수·지급 조건은",
                "\n\n## 추가 협의 사항");
        if (end < 0) return body;

        return body.substring(0, start) + buildAgreementSection(output) + body.substring(end);
    }

    private static String buildEmailEffortSection(JsonNode output) {
        List<String> lines = new ArrayList<>();
        lines.add("2. 예상 작업 및 공수 (잠정)");
        boolean hasLine = false;
        for (JsonNode estimate : output.path("estimates")) {
            for (JsonNode line : estimate.path("lines")) {
                hasLine = true;
                String suffix = line.has("billable") && !line.path("billable").asBoolean(true) ? " (비청구)" : "";
                lines.add("- [" + line.path("role").asText("") + "] " + line.path("task").asText("")
                        + ": " + formatMd(line.path("md").decimalValue()) + " MD" + suffix);
            }
        }
        if (!hasLine) {
            lines.add("- 이번 검토에는 별도로 산정한 작업 공수가 없습니다.");
        }
        return String.join("\n", lines);
    }

    private static String buildEmailPricingSection(JsonNode output) {
        List<String> lines = new ArrayList<>();
        lines.add("3. 예상 견적 및 일정");
        JsonNode pricing = output.path("pricing");
        if (pricing.isObject() && isFreeSupport(output)) {
            // 무상 지원: 금액 대신 추가 비용 없이 지원한다는 안내 (ai-agent _email_facts와 같은 문구)
            lines.add("- 총 예상 공수: " + formatMdText(pricing.path("total_md").asText("0")) + " MD");
            lines.add("- 비용: 이번 요청은 추가 비용 없이 지원합니다.");
            lines.addAll(planCustomerLines(output.path("plan_detail")));
        } else if (pricing.isObject()) {
            lines.add("- 총 예상 공수: " + formatMdText(pricing.path("total_md").asText("0")) + " MD");
            lines.addAll(customerPricingLines(output));
        } else {
            lines.add("- 공수 및 금액: 추가 확인 후 안내 예정");
        }
        List<String> schedules = scheduleSummaryLines(output);
        if (!hasPlan(output) && !schedules.isEmpty()) {
            lines.addAll(schedules);
        }
        return String.join("\n", lines);
    }

    private static String buildAgreementSection(JsonNode output) {
        List<String> lines = new ArrayList<>();
        lines.add("예상 작업·공수·고객 제안 금액 (잠정)");
        for (JsonNode estimate : output.path("estimates")) {
            for (JsonNode line : estimate.path("lines")) {
                String assumption = customerAssumption(line.path("assumption").asText(""));
                String suffix = line.has("billable") && !line.path("billable").asBoolean(true) ? " [비청구]" : "";
                lines.add("- " + line.path("task").asText("") + ": " + formatMd(line.path("md").decimalValue())
                        + " MD" + suffix + " (가정: " + (assumption.isEmpty() ? "없음" : assumption) + ")");
            }
            JsonNode totals = estimate.path("totals");
            lines.add(totals.hasNonNull("price")
                    ? "- 판매 제안가: " + formatWon(totals.path("price").asLong()) + "원 (VAT 별도)"
                    : "- 공수·금액: 미산정 또는 추가 확인 필요");
            if (!hasPlan(output)) {
                lines.add("- 일정 영향: 인력·선행 작업 확인 후 협의 필요");
            }
        }
        JsonNode pricing = output.path("pricing");
        if (pricing.isObject()) {
            lines.add("총 예상 공수: " + formatMdText(pricing.path("total_md").asText("0")) + " MD");
            lines.addAll(customerPricingLines(output));
        }
        return String.join("\n", lines);
    }

    private static List<String> customerPricingLines(JsonNode output) {
        List<String> lines = new ArrayList<>();
        JsonNode pricing = output.path("pricing");
        if (!pricing.isObject()) return lines;

        lines.add("- 인건비 견적: " + formatWon(pricing.path("labor_price").asLong()) + "원");
        addNonZeroWon(lines, "경비 청구액", pricing.path("expense_billable").asLong(0));
        addNonZeroWon(lines, "별도 견적 항목", pricing.path("separate_amount").asLong(0));
        long discount = pricing.path("discount_amount").asLong(0);
        if (discount != 0) {
            lines.add("- 할인: -" + formatWon(discount) + "원");
        }
        addNonZeroWon(lines, "긴급 할증", pricing.path("surcharge_amount").asLong(0));
        addNonZeroWon(lines, "예비비", pricing.path("contingency_amount").asLong(0));
        lines.add("- 공급가액: " + formatWon(pricing.path("supply_amount").asLong()) + "원 (VAT 별도)");
        lines.add("- 부가세: " + formatWon(pricing.path("vat_amount").asLong())
                + "원 / 합계: " + formatWon(pricing.path("total_with_vat").asLong()) + "원 (VAT 포함)");
        if (pricing.path("provisional").asBoolean(false)) {
            lines.add("- 위 금액은 계산 기준 확정 전의 잠정 금액입니다.");
        }

        List<String> planLines = planCustomerLines(output.path("plan_detail"));
        if (!planLines.isEmpty()) {
            lines.addAll(planLines);
            return lines;
        }
        JsonNode detail = output.path("schedule_detail");
        JsonNode days = detail.path("work_business_days_by_role");
        if (days.isObject() && !days.isEmpty()) {
            String basis = detail.path("assumed_full_time").asBoolean(false)
                    ? "전일 투입 가정"
                    : "일 " + detail.path("daily_effective_hours").asText("8") + "시간 투입 기준";
            List<String> roleDays = new ArrayList<>();
            days.properties().forEach(entry -> roleDays.add(entry.getKey() + " " + entry.getValue().asText() + "일"));
            lines.add("- 작업 소요 영업일(" + basis + "): " + String.join(", ", roleDays));
            lines.add("- 착수일·완료일과 일정 영향은 인력 배정과 계획 확인 후 협의합니다. 소요 영업일은 완료 기간이 아닙니다.");
        }
        return lines;
    }

    private static List<String> planCustomerLines(JsonNode planDetail) {
        JsonNode plan = planDetail.path("plan");
        if (!plan.isObject()) return List.of();
        List<String> lines = new ArrayList<>();
        String end = plan.path("estimated_end_date").asText("");
        String baseEnd = plan.path("baseline").path("end").asText("");
        if (!end.isEmpty()) {
            lines.add("- 예상 완료일: " + end + (baseEnd.isEmpty() ? "" : " (변경 전 작업만 계산한 완료일 " + baseEnd + ")"));
        }
        if (plan.hasNonNull("impact_business_days")) {
            lines.add("- 전체 일정 지연: 현재 계획 완료일 " + plan.path("planned_end").asText("")
                    + " 대비 " + plan.path("impact_business_days").asInt() + "영업일");
            lines.add("- 변경 요청으로 추가되는 일정 영향: 변경 전 작업만의 완료일 대비 "
                    + plan.path("impact_vs_baseline_business_days").asInt() + "영업일");
        } else if (plan.hasNonNull("impact_vs_baseline_business_days")) {
            lines.add("- 일정 영향: 현재 계획 완료일 미입력. 기존 작업 일정 대비 "
                    + plan.path("impact_vs_baseline_business_days").asInt() + "영업일");
        }
        for (JsonNode a : planDetail.path("assumptions")) {
            if (a.asText("").contains("진척률")) {
                lines.add("- 기존 작업의 남은 시간은 공유된 WBS의 진척률을 기준으로 추정했습니다.");
                break;
            }
        }
        lines.add("- 위 일정은 공유된 작업 계획·인력 가용 시간을 전제로 한 예상이며 착수 일정 확정 후 다시 안내드립니다.");
        return lines;
    }

    private static List<String> scheduleSummaryLines(JsonNode output) {
        if (output.path("estimates").isEmpty()) return List.of();
        return List.of("- 일정 영향: 인력 및 선행 작업 확인 후 별도 협의");
    }

    private static boolean hasPlan(JsonNode output) {
        return output.path("plan_detail").path("plan").isObject();
    }

    private static void setPlanUnavailable(
            ObjectNode output,
            JsonNode oldPlanDetail,
            ObjectMapper mapper,
            String reason,
            List<String> unassigned
    ) {
        ObjectNode next = mapper.createObjectNode();
        next.put("formula_version", "schedule-v1");
        next.putNull("plan");
        next.put("unavailable_reason", reason);
        ArrayNode arr = next.putArray("unassigned");
        unassigned.forEach(arr::add);
        if (oldPlanDetail.path("assumptions").isArray()) {
            next.set("assumptions", oldPlanDetail.path("assumptions").deepCopy());
        }
        output.set("plan_detail", next);
    }

    private static List<String> stringList(JsonNode node) {
        List<String> list = new ArrayList<>();
        if (node.isArray()) {
            for (JsonNode item : node) {
                String text = item.asText("");
                if (!text.isBlank()) list.add(text);
            }
        }
        return list;
    }

    private static void addNonZeroWon(List<String> lines, String label, long amount) {
        if (amount != 0) {
            lines.add("- " + label + ": " + formatWon(amount) + "원");
        }
    }

    private static String customerAssumption(String raw) {
        if (raw == null || raw.isBlank()) return "";
        int idx = raw.indexOf(BREAKDOWN_MARK);
        String base = idx >= 0 ? raw.substring(0, idx) : raw;
        return INTERNAL_TAG_PATTERN.matcher(base).replaceAll("").trim();
    }

    private static int findFirstIndex(String text, int fromIndex, String... markers) {
        int best = -1;
        for (String marker : markers) {
            int found = text.indexOf(marker, fromIndex);
            if (found >= 0 && (best < 0 || found < best)) {
                best = found;
            }
        }
        return best;
    }

    private static String formatMd(BigDecimal md) {
        if (md == null) return "0";
        BigDecimal stripped = md.stripTrailingZeros();
        return stripped.signum() == 0 ? "0" : stripped.toPlainString();
    }

    private static String formatMdText(String text) {
        try {
            return formatMd(new BigDecimal(text));
        } catch (Exception ignored) {
            return text;
        }
    }

    private static String formatWon(long amount) {
        return NumberFormat.getNumberInstance(Locale.US).format(amount);
    }
}
