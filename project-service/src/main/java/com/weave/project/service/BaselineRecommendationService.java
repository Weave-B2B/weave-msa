package com.weave.project.service;

import com.weave.global.auth.CurrentMember;
import com.weave.project.dto.BaselineRecommendationDtos.Mark;
import com.weave.project.dto.BaselineRecommendationDtos.RecommendationResponse;
import com.weave.project.dto.BaselineRecommendationDtos.Row;
import com.weave.project.entity.Baseline;
import com.weave.project.entity.BaselineDocument;
import com.weave.project.entity.Document;
import com.weave.project.entity.DocumentVersion;
import com.weave.project.entity.Project;
import com.weave.project.entity.enums.BaselineStatus;
import com.weave.project.entity.enums.DocumentSubtype;
import com.weave.project.entity.enums.DocumentType;
import com.weave.project.entity.enums.JudgmentRole;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.repository.BaselineDocumentRepository;
import com.weave.project.repository.BaselineRepository;
import com.weave.project.repository.DocumentRepository;
import com.weave.project.repository.DocumentVersionRepository;
import com.weave.project.service.DocumentRegistrationAiClient.AiRecommendation;
import com.weave.project.service.DocumentRegistrationAiClient.DocAssessment;
import com.weave.project.service.DocumentRegistrationAiClient.RecommendCandidate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 기준선 AI 추천 (이 프로젝트의 PM). 지금 기준선을 출발점으로 사용중·추가·교체·제외·넣지 않은 후보를 정한다.
 * 버전·넣을지·역할은 규칙이 정하고, AI는 표지를 읽어 같은 프로젝트인지·합의됐는지·효력일·한 줄 이유만 판단한다.
 * AI가 없거나 실패해도 규칙만으로 추천하고 aiAvailable=false로 알린다. 저장하지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BaselineRecommendationService {

    /** 자동 등록이 버전 메모에 남기는 초안 표시 (화면 autoRegisterLogic.ts DRAFT_MARK와 같다) */
    static final String DRAFT_MARK = "초안·미승인 표시";
    static final int MAX_DOCS = 40;

    private final ProjectAccessChecker accessChecker;
    private final DocumentRepository documentRepository;
    private final DocumentVersionRepository documentVersionRepository;
    private final BaselineRepository baselineRepository;
    private final BaselineDocumentRepository baselineDocumentRepository;
    private final DocumentRegistrationAiClient aiClient;

    public RecommendationResponse recommend(UUID projectId, CurrentMember member) {
        return recommend(projectId, member, Set.of());
    }

    /** only가 있으면 그 문서만 AI가 읽는다. 화면은 응답에서 그 문서의 줄만 가져가 붙인다 */
    public RecommendationResponse recommend(UUID projectId, CurrentMember member, Set<UUID> only) {
        Project project = accessChecker.getProjectAsPm(projectId, member);
        Optional<Baseline> active = baselineRepository.findFirstByProjectAndBaselineStatus(project, BaselineStatus.ACTIVE);
        List<BaselineDocument> current = active.map(baselineDocumentRepository::findWithVersionByBaseline).orElse(List.of());

        List<DocInfo> docs = new ArrayList<>();
        Set<UUID> seen = new java.util.HashSet<>();
        for (Document d : documentRepository.findByProjectAndDeletedAtIsNull(project)) {
            if (d.getDocumentType().isImpactOnly()) continue;
            seen.add(d.getDocumentId());
            List<VersionInfo> versions = documentVersionRepository.findAllByDocument(d).stream()
                    .map(BaselineRecommendationService::versionInfo).toList();
            docs.add(new DocInfo(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentCode(), d.getDocumentType(),
                    subtypeOf(d), false, versions));
        }
        Map<UUID, CurrentInfo> currentByDoc = new LinkedHashMap<>();
        for (BaselineDocument bd : current) {
            DocumentVersion v = bd.getDocumentVersion();
            Document d = v.getDocument();
            currentByDoc.put(d.getDocumentId(), new CurrentInfo(v.getDocumentVersionId(), v.getDocumentVersionNo(), bd.getJudgmentRole()));
            if (!seen.contains(d.getDocumentId())) {   // 문서함에서 지운 문서 — 제외 대상
                docs.add(new DocInfo(d.getDocumentId(), d.getDocumentTitle(), d.getDocumentCode(), d.getDocumentType(),
                        subtypeOf(d), true, List.of(versionInfo(v))));
            }
        }

        Map<UUID, Assessment> assessments = new HashMap<>();
        String aiSummary = null;
        com.fasterxml.jackson.databind.JsonNode masking = null;
        boolean aiAvailable = false;
        List<RecommendCandidate> candidates = aiCandidates(only.isEmpty() ? docs : docs.stream().filter(d -> only.contains(d.documentId())).toList(), currentByDoc);
        if (candidates.isEmpty()) {
            aiAvailable = true;
        } else {
            try {
                Optional<AiRecommendation> ai = aiClient.recommend(project.getProjectId(), project.getProjectName(), project.getCustomerName(), candidates);
                if (ai.isPresent()) {
                    aiAvailable = true;
                    aiSummary = ai.get().summary();
                    masking = ai.get().masking();
                    for (DocAssessment a : Optional.ofNullable(ai.get().documents()).orElse(List.of())) {
                        assessments.put(UUID.fromString(a.documentVersionId()),
                                new Assessment(a.sameProject(), a.agreed(), parseDate(a.effectiveDate()), a.reason(), a.coverProject(), a.textRead()));
                    }
                }
            } catch (RuntimeException e) {
                log.warn("기준선 AI 추천 실패 projectId={} cause={}", projectId, e.getClass().getSimpleName());
            }
        }
        return build(active.map(Baseline::getBaselineId).orElse(null), active.map(Baseline::getBaselineVersionNo).orElse(null),
                active.map(Baseline::getBaselineEffectiveDate).orElse(null), docs, currentByDoc, assessments, aiSummary,
                aiAvailable, LocalDate.now()).withMasking(masking);
    }

    /** AI에 보낼 문서: 문서마다 고른 버전 하나. 많으면 지금 기준선 문서와 최근 문서를 먼저 */
    static List<RecommendCandidate> aiCandidates(List<DocInfo> docs, Map<UUID, CurrentInfo> currentByDoc) {
        return docs.stream().filter(d -> !d.deleted())
                .map(d -> Map.entry(d, Optional.ofNullable(pick(d))))
                .filter(e -> e.getValue().isPresent())
                .sorted(Comparator.comparing((Map.Entry<DocInfo, Optional<VersionInfo>> e) -> !currentByDoc.containsKey(e.getKey().documentId()))
                        .thenComparing(e -> e.getValue().get().createdOrder(), Comparator.reverseOrder()))
                .limit(MAX_DOCS)
                .map(e -> {
                    DocInfo d = e.getKey();
                    VersionInfo v = e.getValue().get();
                    return new RecommendCandidate(v.id().toString(), d.title(), d.subtype().name(), v.no(),
                            currentByDoc.containsKey(d.documentId()) && currentByDoc.get(d.documentId()).versionId().equals(v.id()),
                            currentByDoc.containsKey(d.documentId()) ? currentByDoc.get(d.documentId()).versionNo() : null,
                            v.objectKey(), v.mimeType(), v.note());
                }).toList();
    }

    /** 문서마다 넣을 버전: 색인이 끝난 최신 확정본. 초안 표시가 있으면 그 전 버전 */
    static VersionInfo pick(DocInfo d) {
        return d.versions().stream()
                .filter(v -> v.ready() && !v.draft())
                .max(Comparator.comparingInt(VersionInfo::no))
                .orElse(null);
    }

    static RecommendationResponse build(UUID baseId, Integer baseNo, LocalDate baseEffective, List<DocInfo> docs,
                                        Map<UUID, CurrentInfo> currentByDoc, Map<UUID, Assessment> assessments,
                                        String aiSummary, boolean aiAvailable, LocalDate today) {
        List<Row> included = new ArrayList<>(), excluded = new ArrayList<>(), candidates = new ArrayList<>();
        List<LocalDate> changeDates = new ArrayList<>();
        String latestDateTitle = null;
        LocalDate latestDate = null;
        for (DocInfo d : docs) {
            CurrentInfo cur = currentByDoc.get(d.documentId());
            VersionInfo chosen = pick(d);
            Assessment a = chosen == null ? null : assessments.get(chosen.id());
            VersionInfo newestReady = d.versions().stream().filter(VersionInfo::ready).max(Comparator.comparingInt(VersionInfo::no)).orElse(null);
            boolean newerDraft = newestReady != null && newestReady.draft() && (chosen == null || newestReady.no() > chosen.no());
            boolean otherProject = a != null && "no".equals(a.sameProject());
            String cover = a != null ? a.coverProject() : null;

            if (cur != null) {
                if (d.deleted()) {
                    excluded.add(row(Mark.EXCLUDE, d, versionOf(d, cur.versionId()), null, cur.role(), "문서함에서 삭제된 문서예요", false, null));
                    continue;
                }
                VersionInfo curV = versionOf(d, cur.versionId());
                List<String> checks = new ArrayList<>();
                if (otherProject) checks.add("표지의 프로젝트 이름이 달라요");
                if (newerDraft) checks.add("새 버전 V" + newestReady.no() + " 있음(초안이라 교체 안 함)");
                if (chosen != null && chosen.no() > cur.versionNo()) {
                    if (a != null && "not_agreed".equals(a.agreed()) && needsAgreement(d.subtype())) {
                        checks.add("새 버전 V" + chosen.no() + "이 합의 전으로 보여 교체 안 함");
                        included.add(row(Mark.KEEP, d, curV, null, cur.role(), "변경 없음", true, String.join(" · ", checks)));
                    } else {
                        String reason = a != null && a.reason() != null ? a.reason() : "새 확정 버전 V" + chosen.no();
                        if (!aiAvailable) checks.add("AI 확인을 못 했어요");
                        included.add(row(Mark.REPLACE, d, chosen, cur.versionNo(), cur.role(), reason, !checks.isEmpty(), String.join(" · ", checks)));
                        LocalDate date = effective(a, chosen);
                        if (date != null && (latestDate == null || date.isAfter(latestDate))) { latestDate = date; latestDateTitle = d.title(); }
                        changeDates.add(date);
                    }
                } else {
                    included.add(row(Mark.KEEP, d, curV, null, cur.role(), keepReason(assessments.get(cur.versionId())), !checks.isEmpty(), String.join(" · ", checks)));
                }
                continue;
            }
            if (d.deleted()) continue;
            if (chosen == null) {
                boolean indexing = d.versions().stream().anyMatch(v -> !v.ready() && !v.failed());
                if (newerDraft) {
                    candidates.add(row(Mark.CANDIDATE, d, newestReady, null, defaultRole(d), "초안 표시가 있어 넣지 않았어요", false, null).grouped("NOT_AGREED", cover));
                } else if (indexing) {
                    candidates.add(row(Mark.CANDIDATE, d, latestOf(d), null, defaultRole(d), "AI가 아직 읽는 중이라 넣을 수 없어요", false, null).grouped("WAITING", cover));
                }
                continue;
            }
            String reason = a != null && a.reason() != null ? a.reason() : null;
            if (otherProject) {
                candidates.add(row(Mark.CANDIDATE, d, chosen, null, defaultRole(d), reason, true, "표지의 프로젝트 이름이 달라요").grouped("OTHER_PROJECT", cover));
            } else if (d.subtype() == DocumentSubtype.CHANGE_REQUEST) {
                candidates.add(row(Mark.CANDIDATE, d, chosen, null, defaultRole(d), "변경요청서는 합의 전 요청 문서라 넣지 않았어요", false, null).grouped("NOT_AGREED", cover));
            } else if ("기타·참고".equals(d.subtype().group())) {
                candidates.add(row(Mark.CANDIDATE, d, chosen, null, defaultRole(d), "참고 자료라 기본으로 넣지 않았어요", false, null).grouped("REFERENCE", cover));
            } else if (a != null && needsAgreement(d.subtype()) && !"agreed".equals(a.agreed())) {
                String why = "not_agreed".equals(a.agreed()) ? "합의 전 문서로 보여요" : "합의·승인 표시를 찾지 못했어요";
                candidates.add(row(Mark.CANDIDATE, d, chosen, null, defaultRole(d), reason, true, why).grouped("not_agreed".equals(a.agreed()) ? "NOT_AGREED" : "CHECK", cover));
            } else if (a != null && "not_agreed".equals(a.agreed())) {
                candidates.add(row(Mark.CANDIDATE, d, chosen, null, defaultRole(d), reason, true, "검토 중·초안 문서로 보여요").grouped("NOT_AGREED", cover));
            } else {
                List<String> checks = new ArrayList<>();
                if (!aiAvailable) checks.add("AI 확인을 못 했어요");
                else if (a == null) checks.add("AI가 이 문서를 보지 못했어요");
                else if ("unclear".equals(a.sameProject())) checks.add("표지에서 프로젝트를 확인하지 못했어요");
                if (!checks.isEmpty()) {
                    // 같은 프로젝트인지 확인 못 한 문서는 자동으로 넣지 않고 후보로 둔다 (12-11 결정: 애매하면 후보 + 확인 필요)
                    candidates.add(row(Mark.CANDIDATE, d, chosen, null, defaultRole(d), reason, true, String.join(" · ", checks)).grouped("CHECK", cover));
                    continue;
                }
                included.add(row(Mark.ADD, d, chosen, null, defaultRole(d), reason == null ? "새 문서" : reason, false, null));
                LocalDate date = effective(a, chosen);
                if (date != null && (latestDate == null || date.isAfter(latestDate))) { latestDate = date; latestDateTitle = d.title(); }
                changeDates.add(date);
            }
        }
        // 추가·교체를 위에, 사용중을 아래에
        included.sort(Comparator.comparingInt((Row r) -> r.mark() == Mark.KEEP ? 1 : 0).thenComparing(Row::title));
        long adds = included.stream().filter(r -> r.mark() == Mark.ADD).count();
        long replaces = included.stream().filter(r -> r.mark() == Mark.REPLACE).count();
        boolean unchanged = adds == 0 && replaces == 0 && excluded.isEmpty();

        LocalDate suggested;
        String dateReason;
        if (unchanged) { suggested = today; dateReason = null; }
        else if (latestDate == null) { suggested = today; dateReason = "새로 넣는 문서에 효력일이 없어 오늘로 두었어요"; }
        else if (baseEffective != null && latestDate.isBefore(baseEffective)) {
            suggested = today; dateReason = latestDateTitle + " 효력일(" + latestDate + ")이 지금 기준선 적용일보다 앞이라 오늘로 두었어요";
        } else { suggested = latestDate; dateReason = latestDateTitle + " 효력일"; }

        String summary = unchanged ? "지금 기준선과 달라진 점이 없어요."
                : aiSummary != null && !aiSummary.isBlank() ? aiSummary
                : changeSummary(included, excluded);
        java.util.function.UnaryOperator<Row> cover = r -> {
            Assessment a = r.documentVersionId() == null ? null : assessments.get(r.documentVersionId());
            return a == null ? r : r.withCover(a.sameProject(), a.agreed(), a.effectiveDate(), a.coverProject(), a.textRead());
        };
        included.replaceAll(cover);
        excluded.replaceAll(cover);
        candidates.replaceAll(cover);
        return new RecommendationResponse(baseId, baseNo, included, excluded, candidates, missing(included), summary,
                suggested, dateReason, unchanged, aiAvailable, null);
    }

    /** 그대로 쓰는 문서의 근거 — AI가 표지에서 본 것이 있으면 그것을 */
    static String keepReason(Assessment a) {
        return a != null && a.reason() != null && !a.reason().isBlank() ? "변경 없음 · " + a.reason() : "변경 없음";
    }

    /** AI 요약이 없을 때 — 무엇이 바뀌는지 문서 이름으로 적는다 */
    static String changeSummary(List<Row> included, List<Row> excluded) {
        List<String> parts = new ArrayList<>();
        String add = included.stream().filter(r -> r.mark() == Mark.ADD).map(Row::title).collect(Collectors.joining(", "));
        String rep = included.stream().filter(r -> r.mark() == Mark.REPLACE).map(r -> r.title() + " V" + r.fromVersionNo() + "→V" + r.versionNo()).collect(Collectors.joining(", "));
        String exc = excluded.stream().map(Row::title).collect(Collectors.joining(", "));
        if (!add.isEmpty()) parts.add("추가: " + add);
        if (!rep.isEmpty()) parts.add("교체: " + rep);
        if (!exc.isEmpty()) parts.add("제외: " + exc);
        String text = String.join(" · ", parts);
        return text.length() > 900 ? text.substring(0, 900) + "…" : text;
    }

    /** 계약·금액·승인 문서는 서명·승인 표시가 있어야 넣는다. 과업·명세는 '검토 중·초안'일 때만 뺀다 */
    static boolean needsAgreement(DocumentSubtype s) {
        return "계약·합의".equals(s.group()) || "승인·검수".equals(s.group())
                || s == DocumentSubtype.QUOTATION || s == DocumentSubtype.COST_BREAKDOWN || s == DocumentSubtype.CONTRACT_AMOUNT;
    }

    static List<String> missing(List<Row> included) {
        Set<String> subtypes = new java.util.HashSet<>();
        included.forEach(r -> subtypes.add(r.documentSubtype()));
        List<String> out = new ArrayList<>();
        if (subtypes.stream().noneMatch(s -> Set.of("CONTRACT", "AMENDMENT", "SUPPLEMENTARY_AGREEMENT").contains(s)))
            out.add("계약서가 없어요");
        if (subtypes.stream().noneMatch(s -> Set.of("STATEMENT_OF_WORK", "REQUIREMENTS_DEFINITION", "FUNCTIONAL_SPEC", "SCREEN_DESIGN").contains(s)))
            out.add("과업 범위 문서(과업지시서·요구사항정의서·기능명세서)가 없어요");
        if (subtypes.stream().noneMatch(s -> Set.of("QUOTATION", "COST_BREAKDOWN", "CONTRACT_AMOUNT").contains(s)))
            out.add("금액 문서(견적서·산출내역서)가 없어요");
        return out;
    }

    static JudgmentRole defaultRole(DocInfo d) {
        return d.type() == DocumentType.OTHER ? JudgmentRole.REFERENCE : JudgmentRole.BASELINE;
    }

    private static LocalDate effective(Assessment a, VersionInfo v) {
        if (a != null && a.effectiveDate() != null) return a.effectiveDate();
        return v.effectiveDate();
    }

    private static VersionInfo versionOf(DocInfo d, UUID id) {
        return d.versions().stream().filter(v -> v.id().equals(id)).findFirst().orElse(latestOf(d));
    }

    private static VersionInfo latestOf(DocInfo d) {
        return d.versions().stream().max(Comparator.comparingInt(VersionInfo::no)).orElse(null);
    }

    private static Row row(Mark mark, DocInfo d, VersionInfo v, Integer from, JudgmentRole role, String reason,
                           boolean check, String checkReason) {
        return new Row(mark, d.documentId(), v == null ? null : v.id(), v == null ? null : v.no(), from, d.title(),
                d.code(), d.type(), d.subtype().name(), d.subtype().label(), d.subtype().group(), role,
                v == null ? null : v.status(), reason, check, check ? checkReason : null);
    }

    private static DocumentSubtype subtypeOf(Document d) {
        return d.getDocumentSubtype() != null ? d.getDocumentSubtype() : DocumentSubtype.defaultFor(d.getDocumentType());
    }

    private static VersionInfo versionInfo(DocumentVersion v) {
        String note = v.getVersionNote();
        return new VersionInfo(v.getDocumentVersionId(), v.getDocumentVersionNo(),
                v.getExtractionStatus() == null ? null : v.getExtractionStatus().name(),
                note, note != null && note.contains(DRAFT_MARK), v.getDocumentEffectiveDate(),
                v.getFileObject().getObjectKey(), v.getFileObject().getMimeType(),
                v.getCreatedAt() == null ? 0L : v.getCreatedAt().toEpochSecond());
    }

    private static LocalDate parseDate(String s) {
        if (s == null) return null;
        try { return LocalDate.parse(s); } catch (DateTimeParseException e) { return null; }
    }

    /** 규칙이 보는 문서·버전 정보 (테스트에서 엔티티 없이 만든다) */
    record DocInfo(UUID documentId, String title, String code, DocumentType type, DocumentSubtype subtype,
                   boolean deleted, List<VersionInfo> versions) {
    }

    record VersionInfo(UUID id, int no, String status, String note, boolean draft, LocalDate effectiveDate,
                       String objectKey, String mimeType, long createdOrder) {
        boolean ready() { return ProcessingStatus.READY.name().equals(status); }
        boolean failed() { return ProcessingStatus.FAILED.name().equals(status); }
    }

    record CurrentInfo(UUID versionId, int versionNo, JudgmentRole role) {
    }

    record Assessment(String sameProject, String agreed, LocalDate effectiveDate, String reason, String coverProject, Boolean textRead) {
        Assessment(String sameProject, String agreed, LocalDate effectiveDate, String reason) {
            this(sameProject, agreed, effectiveDate, reason, null, null);
        }
    }
}
