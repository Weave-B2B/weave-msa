package com.weave.mail.repository;

import com.weave.mail.entity.ChangeRequestMailReply;
import com.weave.mail.entity.ChangeRequestMailReply.Status;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChangeRequestMailReplyRepository extends JpaRepository<ChangeRequestMailReply, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ChangeRequestMailReply r where r.changeRequestId = :changeRequestId and r.idempotencyKey = :key")
    Optional<ChangeRequestMailReply> findForUpdate(@Param("changeRequestId") UUID changeRequestId, @Param("key") String key);

    Optional<ChangeRequestMailReply> findByChangeRequestIdAndIdempotencyKey(UUID changeRequestId, String idempotencyKey);

    List<ChangeRequestMailReply> findAllByChangeRequestIdAndStatusOrderBySentAtDesc(UUID changeRequestId, Status status);
}
