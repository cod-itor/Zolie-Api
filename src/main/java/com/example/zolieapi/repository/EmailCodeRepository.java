package com.example.zolieapi.repository;

import com.example.zolieapi.model.EmailCode;
import com.example.zolieapi.model.enums.EmailCodePurpose;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface EmailCodeRepository extends JpaRepository<EmailCode, UUID> {

    @Query(value = "select 1 from (select pg_advisory_xact_lock(hashtextextended(:key, 0))) locked", nativeQuery = true)
    Integer lock(String key);

    Optional<EmailCode> findFirstByEmailAndPurposeOrderByCreatedAtDesc(String email, EmailCodePurpose purpose);

    Optional<EmailCode> findFirstByEmailAndPurposeAndConsumedAtIsNullOrderByCreatedAtDesc(String email, EmailCodePurpose purpose);

    long countByEmailAndPurposeAndCreatedAtAfter(String email, EmailCodePurpose purpose, Instant after);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update EmailCode c set c.consumedAt = :now where c.email = :email and c.purpose = :purpose and c.consumedAt is null")
    int consumeActive(String email, EmailCodePurpose purpose, Instant now);

    @Modifying
    @Query("delete from EmailCode c where c.createdAt < :before")
    int deleteOlderThan(Instant before);
}
