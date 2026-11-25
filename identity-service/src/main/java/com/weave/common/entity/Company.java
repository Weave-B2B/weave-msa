package com.weave.common.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * company — G파트 소유 (ERD v0.6)
 */
@Entity
@Table(name = "company")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Company {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Column(name = "company_name", nullable = false, length = 255)
    private String companyName;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    /** 사용 목적 (온보딩 워크스페이스 생성 화면의 "주로 어떤 업무에 사용하시나요?"). 권한과 무관한 안내용 정보 */
    @Column(name = "usage_purpose", length = 50)
    private String usagePurpose;

    /** 온보딩 워크스페이스 생성 */
    public static Company create(String companyName, String usagePurpose) {
        Company company = new Company();
        company.companyName = companyName;
        company.usagePurpose = usagePurpose;
        company.createdAt = OffsetDateTime.now(ZoneOffset.UTC);
        return company;
    }
}
