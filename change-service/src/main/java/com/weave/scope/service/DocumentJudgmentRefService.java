package com.weave.scope.service;

import com.weave.scope.dto.DocumentJudgmentRef;
import com.weave.scope.repository.ItemEvidenceRepository;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 문서 버전을 AI 근거로 쓴 기존 판정 조회 (#127). 문서 검토의 PRIOR_JUDGMENT_IMPACT 판단 재료 */
@Service
@RequiredArgsConstructor
public class DocumentJudgmentRefService {

    private final ItemEvidenceRepository itemEvidenceRepository;

    @Transactional(readOnly = true)
    public List<DocumentJudgmentRef> find(UUID projectId, Collection<UUID> documentChunkIds) {
        if (projectId == null || documentChunkIds == null || documentChunkIds.isEmpty()) {
            return List.of();
        }
        return itemEvidenceRepository.findAiJudgmentRefs(projectId, documentChunkIds.stream().distinct().toList())
                .stream().map(DocumentJudgmentRefService::toRef).toList();
    }

    static DocumentJudgmentRef toRef(Object[] r) {
        return new DocumentJudgmentRef(uuid(r[0]), (String) r[1], (String) r[2], uuid(r[3]), uuid(r[4]), (String) r[5],
                uuid(r[6]), (String) r[7], uuid(r[8]), (String) r[9]);
    }

    private static UUID uuid(Object value) {
        if (value == null) return null;
        return value instanceof UUID u ? u : UUID.fromString(value.toString());
    }
}
