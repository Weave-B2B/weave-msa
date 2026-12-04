package com.weave.integration.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * external_oauth_connection — 구성원별 외부 서비스 OAuth 2.0 연결.
 * refresh/access token은 암호화한 값만 보관한다.
 */
@Entity
@Table(name = "external_oauth_connection")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExternalOAuthConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "connection_id", nullable = false, updatable = false)
    private UUID connectionId;

    @Column(name = "company_member_id", nullable = false, updatable = false)
    private UUID companyMemberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 30, updatable = false)
    private IntegrationProvider provider;

    @Column(name = "site_id", nullable = false, length = 255, updatable = false)
    private String siteId;

    @Column(name = "site_name", length = 255)
    private String siteName;

    @Column(name = "site_url", length = 500)
    private String siteUrl;

    @Column(name = "external_account_id", length = 255)
    private String externalAccountId;

    @Column(name = "account_label", length = 320)
    private String accountLabel;

    @Column(name = "refresh_token_enc", nullable = false, columnDefinition = "text")
    private String refreshTokenEnc;

    @Column(name = "access_token_enc", columnDefinition = "text")
    private String accessTokenEnc;

    @Column(name = "access_token_expires_at")
    private OffsetDateTime accessTokenExpiresAt;

    @Column(name = "scopes", columnDefinition = "text")
    private String scopes;

    @Enumerated(EnumType.STRING)
    @Column(name = "connection_status", nullable = false, length = 30)
    private IntegrationConnectionStatus connectionStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata_json", columnDefinition = "jsonb")
    private String metadataJson;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static ExternalOAuthConnection connect(
            UUID companyMemberId,
            IntegrationProvider provider,
            String siteId,
            String siteName,
            String siteUrl,
            String externalAccountId,
            String accountLabel,
            String refreshTokenEnc,
            String accessTokenEnc,
            OffsetDateTime accessTokenExpiresAt,
            String scopes,
            String metadataJson,
            OffsetDateTime now) {
        ExternalOAuthConnection conn = new ExternalOAuthConnection();
        conn.companyMemberId = companyMemberId;
        conn.provider = provider;
        conn.siteId = siteId;
        conn.siteName = siteName;
        conn.siteUrl = siteUrl;
        conn.externalAccountId = externalAccountId;
        conn.accountLabel = accountLabel;
        conn.refreshTokenEnc = refreshTokenEnc;
        conn.accessTokenEnc = accessTokenEnc;
        conn.accessTokenExpiresAt = accessTokenExpiresAt;
        conn.scopes = scopes;
        conn.metadataJson = metadataJson;
        conn.connectionStatus = IntegrationConnectionStatus.ACTIVE;
        conn.createdAt = now;
        conn.updatedAt = now;
        return conn;
    }

    public void reconnect(
            String siteName,
            String siteUrl,
            String externalAccountId,
            String accountLabel,
            String refreshTokenEnc,
            String accessTokenEnc,
            OffsetDateTime accessTokenExpiresAt,
            String scopes,
            String metadataJson,
            OffsetDateTime now) {
        this.siteName = siteName;
        this.siteUrl = siteUrl;
        this.externalAccountId = externalAccountId;
        this.accountLabel = accountLabel;
        this.refreshTokenEnc = refreshTokenEnc;
        this.accessTokenEnc = accessTokenEnc;
        this.accessTokenExpiresAt = accessTokenExpiresAt;
        this.scopes = scopes;
        this.metadataJson = metadataJson;
        this.connectionStatus = IntegrationConnectionStatus.ACTIVE;
        this.updatedAt = now;
    }

    public void updateTokens(
            String refreshTokenEnc,
            String accessTokenEnc,
            OffsetDateTime accessTokenExpiresAt,
            OffsetDateTime now) {
        if (refreshTokenEnc != null && !refreshTokenEnc.isBlank()) {
            this.refreshTokenEnc = refreshTokenEnc;
        }
        this.accessTokenEnc = accessTokenEnc;
        this.accessTokenExpiresAt = accessTokenExpiresAt;
        this.connectionStatus = IntegrationConnectionStatus.ACTIVE;
        this.updatedAt = now;
    }

    public void updateMetadata(String externalAccountId, String accountLabel, String metadataJson, OffsetDateTime now) {
        if (externalAccountId != null) {
            this.externalAccountId = externalAccountId;
        }
        if (accountLabel != null) {
            this.accountLabel = accountLabel;
        }
        this.metadataJson = metadataJson;
        this.updatedAt = now;
    }

    public void markExpired(OffsetDateTime now) {
        this.connectionStatus = IntegrationConnectionStatus.EXPIRED;
        this.accessTokenEnc = null;
        this.accessTokenExpiresAt = null;
        this.updatedAt = now;
    }

    public void markError(OffsetDateTime now) {
        this.connectionStatus = IntegrationConnectionStatus.ERROR;
        this.updatedAt = now;
    }

    public void disconnect(OffsetDateTime now) {
        this.connectionStatus = IntegrationConnectionStatus.REVOKED;
        this.refreshTokenEnc = "";
        this.accessTokenEnc = null;
        this.accessTokenExpiresAt = null;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return this.connectionStatus == IntegrationConnectionStatus.ACTIVE;
    }
}
