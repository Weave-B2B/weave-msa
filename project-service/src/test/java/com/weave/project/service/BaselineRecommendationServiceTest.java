package com.weave.project.service;

import com.weave.project.dto.BaselineRecommendationDtos.Mark;
import com.weave.project.dto.BaselineRecommendationDtos.RecommendationResponse;
import com.weave.project.dto.BaselineRecommendationDtos.Row;
import com.weave.project.entity.enums.DocumentSubtype;
import com.weave.project.entity.enums.JudgmentRole;
import com.weave.project.service.BaselineRecommendationService.Assessment;
import com.weave.project.service.BaselineRecommendationService.CurrentInfo;
import com.weave.project.service.BaselineRecommendationService.DocInfo;
import com.weave.project.service.BaselineRecommendationService.VersionInfo;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BaselineRecommendationServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);
    private static final String DRAFT = BaselineRecommendationService.DRAFT_MARK;

    private final List<DocInfo> docs = new ArrayList<>();
    private final Map<UUID, CurrentInfo> current = new HashMap<>();
    private final Map<UUID, Assessment> ai = new HashMap<>();

    private static VersionInfo v(int no, String status, String note, LocalDate eff) {
        return new VersionInfo(UUID.randomUUID(), no, status, note, note != null && note.contains(DRAFT), eff, "k", "application/pdf", no);
    }

    private static VersionInfo ready(int no) {
        return v(no, "READY", null, null);
    }

    private DocInfo doc(String title, DocumentSubtype subtype, VersionInfo... versions) {
        DocInfo d = new DocInfo(UUID.randomUUID(), title, "C", subtype.documentType(), subtype, false, List.of(versions));
        docs.add(d);
        return d;
    }

    private void inCurrent(DocInfo d, VersionInfo v, JudgmentRole role) {
        current.put(d.documentId(), new CurrentInfo(v.id(), v.no(), role));
    }

    private void says(VersionInfo v, String sameProject, String agreed, LocalDate eff, String reason) {
        ai.put(v.id(), new Assessment(sameProject, agreed, eff, reason));
    }

    private RecommendationResponse run(boolean aiAvailable) {
        return BaselineRecommendationService.build(UUID.randomUUID(), 1, LocalDate.of(2026, 11, 2), docs, current, ai,
                "변경합의서 체결", aiAvailable, TODAY);
    }

    private static Row find(List<Row> rows, String title) {
        return rows.stream().filter(r -> r.title().equals(title)).findFirst().orElseThrow();
    }

    @Test
    void unchanged_current_baseline_is_reported_and_not_rebuilt() {
        VersionInfo c1 = ready(1);
        DocInfo contract = doc("계약서", DocumentSubtype.CONTRACT, c1);
        inCurrent(contract, c1, JudgmentRole.BASELINE);
        says(c1, "yes", "agreed", null, "서명 확인");

        RecommendationResponse r = run(true);
        assertThat(r.unchanged()).isTrue();
        assertThat(r.summary()).contains("달라진 점이 없어요");
        assertThat(r.included()).extracting(Row::mark).containsExactly(Mark.KEEP);
    }

    @Test
    void newer_agreed_version_replaces_and_keeps_current_role() {
        VersionInfo c1 = ready(1), c2 = ready(2);
        DocInfo contract = doc("계약서", DocumentSubtype.CONTRACT, c1, c2);
        inCurrent(contract, c1, JudgmentRole.REFERENCE);
        says(c2, "yes", "agreed", LocalDate.of(2026, 12, 5), "양사 서명, 효력일 12-05");

        Row row = find(run(true).included(), "계약서");
        assertThat(row.mark()).isEqualTo(Mark.REPLACE);
        assertThat(row.fromVersionNo()).isEqualTo(1);
        assertThat(row.versionNo()).isEqualTo(2);
        assertThat(row.role()).isEqualTo(JudgmentRole.REFERENCE);
        assertThat(row.reason()).isEqualTo("양사 서명, 효력일 12-05");
    }

    @Test
    void newer_draft_version_does_not_replace_and_is_flagged() {
        VersionInfo s1 = ready(1), s2 = v(2, "READY", "AI 판단: … · " + DRAFT + " (초안)", null);
        DocInfo sow = doc("과업지시서", DocumentSubtype.STATEMENT_OF_WORK, s1, s2);
        inCurrent(sow, s1, JudgmentRole.BASELINE);

        Row row = find(run(true).included(), "과업지시서");
        assertThat(row.mark()).isEqualTo(Mark.KEEP);
        assertThat(row.versionNo()).isEqualTo(1);
        assertThat(row.needsCheck()).isTrue();
        assertThat(row.checkReason()).contains("새 버전 V2 있음(초안이라 교체 안 함)");
    }

    @Test
    void newer_contract_version_that_is_not_agreed_does_not_replace() {
        VersionInfo c1 = ready(1), c2 = ready(2);
        DocInfo contract = doc("계약서", DocumentSubtype.CONTRACT, c1, c2);
        inCurrent(contract, c1, JudgmentRole.BASELINE);
        says(c2, "yes", "not_agreed", null, "검토용 초안");

        Row row = find(run(true).included(), "계약서");
        assertThat(row.mark()).isEqualTo(Mark.KEEP);
        assertThat(row.checkReason()).contains("합의 전으로 보여 교체 안 함");
    }

    @Test
    void current_document_from_another_project_is_kept_but_flagged_not_removed() {
        VersionInfo f1 = ready(1);
        DocInfo fsp = doc("다른 명세서", DocumentSubtype.FUNCTIONAL_SPEC, f1);
        inCurrent(fsp, f1, JudgmentRole.BASELINE);
        says(f1, "no", "not_applicable", null, "표지 프로젝트가 HEAPY");

        RecommendationResponse r = run(true);
        Row row = find(r.included(), "다른 명세서");
        assertThat(row.mark()).isEqualTo(Mark.KEEP);
        assertThat(row.checkReason()).contains("표지의 프로젝트 이름이 달라요");
        assertThat(r.excluded()).isEmpty();
    }

    @Test
    void deleted_current_document_is_excluded() {
        VersionInfo q1 = ready(1);
        DocInfo quo = new DocInfo(UUID.randomUUID(), "견적서", "Q", DocumentSubtype.QUOTATION.documentType(),
                DocumentSubtype.QUOTATION, true, List.of(q1));
        docs.add(quo);
        inCurrent(quo, q1, JudgmentRole.BASELINE);

        RecommendationResponse r = run(true);
        assertThat(r.excluded()).extracting(Row::mark, Row::reason).containsExactly(org.assertj.core.groups.Tuple.tuple(Mark.EXCLUDE, "문서함에서 삭제된 문서예요"));
        assertThat(r.unchanged()).isFalse();
    }

    @Test
    void new_agreed_amendment_is_added_and_sets_the_effective_date() {
        VersionInfo a1 = ready(1);
        doc("변경합의서", DocumentSubtype.AMENDMENT, a1);
        says(a1, "yes", "agreed", LocalDate.of(2026, 12, 10), "양사 서명 확인");

        RecommendationResponse r = run(true);
        Row row = find(r.included(), "변경합의서");
        assertThat(row.mark()).isEqualTo(Mark.ADD);
        assertThat(row.role()).isEqualTo(JudgmentRole.BASELINE);
        assertThat(r.suggestedEffectiveDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(r.effectiveDateReason()).isEqualTo("변경합의서 효력일");
        assertThat(r.summary()).isEqualTo("변경합의서 체결");
    }

    @Test
    void effective_date_before_current_baseline_falls_back_to_today() {
        VersionInfo a1 = ready(1);
        doc("변경합의서", DocumentSubtype.AMENDMENT, a1);
        says(a1, "yes", "agreed", LocalDate.of(2026, 10, 1), "서명");
        RecommendationResponse r = run(true);
        assertThat(r.suggestedEffectiveDate()).isEqualTo(TODAY);
        assertThat(r.effectiveDateReason()).contains("지금 기준선 적용일보다 앞");
    }

    @Test
    void unagreed_or_unclear_agreements_become_candidates_needing_a_check() {
        VersionInfo q = ready(1), co = ready(1);
        doc("견적 초안", DocumentSubtype.QUOTATION, q);
        doc("변경합의서", DocumentSubtype.AMENDMENT, co);
        says(q, "yes", "not_agreed", null, "초안 표기");
        says(co, "yes", "unclear", null, "서명란 비어 있음");

        RecommendationResponse r = run(true);
        assertThat(r.included()).isEmpty();
        assertThat(find(r.candidates(), "견적 초안").checkReason()).isEqualTo("합의 전 문서로 보여요");
        assertThat(find(r.candidates(), "변경합의서").checkReason()).isEqualTo("합의·승인 표시를 찾지 못했어요");
    }

    @Test
    void spec_without_signature_is_still_added_unless_it_is_a_draft() {
        VersionInfo f = ready(1), s = ready(1);
        doc("기능명세서", DocumentSubtype.FUNCTIONAL_SPEC, f);
        doc("검토 중 과업지시서", DocumentSubtype.STATEMENT_OF_WORK, s);
        says(f, "yes", "unclear", null, "기능 정의");
        says(s, "yes", "not_agreed", null, "검토 중 표기");

        RecommendationResponse r = run(true);
        assertThat(find(r.included(), "기능명세서").mark()).isEqualTo(Mark.ADD);
        assertThat(find(r.candidates(), "검토 중 과업지시서").needsCheck()).isTrue();
    }

    @Test
    void other_project_change_request_and_reference_material_are_not_added() {
        VersionInfo o = ready(1), cr = ready(1), ref = ready(1), min = ready(1);
        doc("HEAPY 기능명세서", DocumentSubtype.FUNCTIONAL_SPEC, o);
        doc("변경요청서", DocumentSubtype.CHANGE_REQUEST, cr);
        doc("참고자료", DocumentSubtype.REFERENCE, ref);
        doc("회의록", DocumentSubtype.MEETING_MINUTES, min);
        says(o, "no", "not_applicable", null, "표지 프로젝트가 HEAPY");
        says(cr, "yes", "not_agreed", null, "요청 접수");
        says(ref, "yes", "not_applicable", null, "참고");
        says(min, "yes", "not_applicable", null, "회의 기록");

        RecommendationResponse r = run(true);
        assertThat(find(r.candidates(), "HEAPY 기능명세서").checkReason()).isEqualTo("표지의 프로젝트 이름이 달라요");
        assertThat(find(r.candidates(), "변경요청서").reason()).contains("합의 전 요청 문서");
        assertThat(find(r.candidates(), "변경요청서").candidateGroup()).isEqualTo("NOT_AGREED");
        assertThat(find(r.candidates(), "HEAPY 기능명세서").candidateGroup()).isEqualTo("OTHER_PROJECT");
        assertThat(find(r.candidates(), "참고자료").candidateGroup()).isEqualTo("REFERENCE");
        assertThat(find(r.candidates(), "참고자료").reason()).contains("참고 자료");
        Row minutes = find(r.included(), "회의록");
        assertThat(minutes.mark()).isEqualTo(Mark.ADD);
        assertThat(minutes.role()).isEqualTo(JudgmentRole.REFERENCE);
    }

    @Test
    void draft_only_and_still_indexing_documents_are_candidates_with_a_reason() {
        doc("견적 초안", DocumentSubtype.QUOTATION, v(1, "READY", DRAFT, null));
        doc("색인 중 명세서", DocumentSubtype.FUNCTIONAL_SPEC, v(1, "PENDING", null, null));
        doc("실패 문서", DocumentSubtype.FUNCTIONAL_SPEC, v(1, "FAILED", null, null));

        RecommendationResponse r = run(true);
        assertThat(find(r.candidates(), "견적 초안").reason()).contains("초안 표시");
        assertThat(find(r.candidates(), "색인 중 명세서").reason()).contains("읽는 중");
        assertThat(r.candidates()).extracting(Row::title).doesNotContain("실패 문서");
    }

    @Test
    void without_ai_new_documents_stay_candidates_needing_a_check() {
        VersionInfo f = ready(1);
        doc("기능명세서", DocumentSubtype.FUNCTIONAL_SPEC, f);
        RecommendationResponse r = run(false);
        Row row = find(r.candidates(), "기능명세서");
        assertThat(r.aiAvailable()).isFalse();
        assertThat(row.mark()).isEqualTo(Mark.CANDIDATE);
        assertThat(row.checkReason()).isEqualTo("AI 확인을 못 했어요");
    }

    @Test
    void documents_with_unclear_project_are_not_added_automatically() {
        VersionInfo h = ready(1);
        doc("HEAPY 과업범위기술서", DocumentSubtype.STATEMENT_OF_WORK, h);
        says(h, "unclear", "unclear", null, "AI가 이 문서를 판단하지 못했어요");
        RecommendationResponse r = run(true);
        assertThat(r.included()).isEmpty();
        assertThat(find(r.candidates(), "HEAPY 과업범위기술서").checkReason()).isEqualTo("표지에서 프로젝트를 확인하지 못했어요");
        assertThat(find(r.candidates(), "HEAPY 과업범위기술서").candidateGroup()).isEqualTo("CHECK");
    }

    @Test
    void missing_kinds_are_warned_and_changes_sort_before_kept_rows() {
        VersionInfo k = ready(1), a = ready(1);
        DocInfo kept = doc("가 과업지시서", DocumentSubtype.STATEMENT_OF_WORK, k);
        inCurrent(kept, k, JudgmentRole.BASELINE);
        doc("하 기능명세서", DocumentSubtype.FUNCTIONAL_SPEC, a);
        says(a, "yes", "unclear", null, "기능 정의");

        RecommendationResponse r = run(true);
        assertThat(r.included()).extracting(Row::mark).containsExactly(Mark.ADD, Mark.KEEP);
        assertThat(r.missing()).containsExactly("계약서가 없어요", "금액 문서(견적서·산출내역서)가 없어요");
    }

    @Test
    void ai_receives_current_documents_first_and_at_most_the_limit() {
        for (int i = 0; i < BaselineRecommendationService.MAX_DOCS + 5; i++) doc("문서 " + i, DocumentSubtype.FUNCTIONAL_SPEC, ready(1));
        DocInfo cur = docs.get(docs.size() - 1);
        inCurrent(cur, cur.versions().get(0), JudgmentRole.BASELINE);
        var sent = BaselineRecommendationService.aiCandidates(docs, current);
        assertThat(sent).hasSize(BaselineRecommendationService.MAX_DOCS);
        assertThat(sent.get(0).inCurrent()).isTrue();
    }

    @Test
    void without_ai_summary_changes_are_listed_by_name() {
        VersionInfo c1 = ready(1), c2 = ready(2), a = ready(1);
        DocInfo contract = doc("계약서", DocumentSubtype.CONTRACT, c1, c2);
        inCurrent(contract, c1, JudgmentRole.BASELINE);
        doc("기능명세서", DocumentSubtype.FUNCTIONAL_SPEC, a);
        says(c2, "yes", "agreed", null, "서명");
        says(a, "yes", "not_applicable", null, "기능");
        RecommendationResponse r = BaselineRecommendationService.build(UUID.randomUUID(), 1, LocalDate.of(2026, 11, 2), docs, current, ai, "", true, TODAY);
        assertThat(r.summary()).isEqualTo("추가: 기능명세서 · 교체: 계약서 V1→V2");
        Row replaced = find(r.included(), "계약서");
        assertThat(replaced.sameProject()).isEqualTo("yes");
        assertThat(replaced.agreed()).isEqualTo("agreed");
    }
}
