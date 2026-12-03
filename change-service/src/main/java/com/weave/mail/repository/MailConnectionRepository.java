package com.weave.mail.repository;

import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailConnectionStatus;
import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MailConnectionRepository extends JpaRepository<MailConnection, UUID> {

    Optional<MailConnection> findByEmailAddress(String emailAddress);

    Optional<MailConnection> findByCompanyMemberId(UUID companyMemberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from MailConnection c where c.companyMemberId = :memberId")
    Optional<MailConnection> findForUpdateByCompanyMemberId(@Param("memberId") UUID memberId);

    /** 같은 계정의 push가 동시에 와도 동기화는 하나씩 돌도록 행 잠금으로 직렬화한다 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from MailConnection c where c.mailConnectionId = :id")
    Optional<MailConnection> findForSync(@Param("id") UUID id);

    /** watch 갱신 대상: 수집 중이고 만료가 임박했거나 아직 등록하지 않은 연결 */
    @Query("""
            select c from MailConnection c
            where c.connectionStatus = :status
              and (c.watchExpiresAt is null or c.watchExpiresAt < :before)
            """)
    List<MailConnection> findWatchRenewalTargets(@Param("status") MailConnectionStatus status,
                                                 @Param("before") OffsetDateTime before);

    List<MailConnection> findAllByConnectionStatus(MailConnectionStatus status);
}
