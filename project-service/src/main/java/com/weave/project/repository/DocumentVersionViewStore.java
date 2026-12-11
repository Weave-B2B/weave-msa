package com.weave.project.repository;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** document_version_view — 사용자가 본 문서 버전 (NEW·새 버전 배지용) */
@Repository
public class DocumentVersionViewStore {

    private final NamedParameterJdbcTemplate jdbc;

    public DocumentVersionViewStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void markSeen(UUID documentVersionId, UUID companyMemberId) {
        jdbc.update("INSERT INTO document_version_view (document_version_id, company_member_id) VALUES (:v, :m) "
                        + "ON CONFLICT (document_version_id, company_member_id) DO NOTHING",
                new MapSqlParameterSource("v", documentVersionId).addValue("m", companyMemberId));
    }

    public Set<UUID> seenVersionIds(UUID companyMemberId, Collection<UUID> versionIds) {
        if (companyMemberId == null || versionIds.isEmpty()) return Set.of();
        return new HashSet<>(jdbc.queryForList("SELECT document_version_id FROM document_version_view "
                        + "WHERE company_member_id = :m AND document_version_id IN (:ids)",
                new MapSqlParameterSource("m", companyMemberId).addValue("ids", versionIds), UUID.class));
    }
}
