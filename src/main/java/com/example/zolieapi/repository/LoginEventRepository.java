package com.example.zolieapi.repository;

import com.example.zolieapi.model.LoginEvent;
import com.example.zolieapi.model.enums.LoginMethod;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface LoginEventRepository extends JpaRepository<LoginEvent, UUID> {

    boolean existsByUserId(UUID userId);

    boolean existsByUserIdAndDeviceKey(UUID userId, String deviceKey);

    boolean existsByUserIdAndPlatformAndNetworkAndCreatedAtAfter(UUID userId, String platform, String network,
                                                                 Instant after);

    Optional<LoginEvent> findByNotMeTokenHash(String notMeTokenHash);

    @Query(value = """
            select e.* from login_events e
            where e.user_id = :userId and (e.created_at, e.id) < (:time, :id)
            order by e.created_at desc, e.id desc limit :limit
            """, nativeQuery = true)
    List<LoginEvent> findPage(UUID userId, Instant time, UUID id, int limit);

    @Query(value = """
            select e.* from login_events e
            where e.user_id = :userId and e.method <> 'device' and e.disowned_at is null
              and e.created_at between :from and :to
            order by abs(extract(epoch from (e.created_at - cast(:authTime as timestamptz)))), e.created_at desc
            limit 1
            """, nativeQuery = true)
    Optional<LoginEvent> findSignInNear(UUID userId, Instant authTime, Instant from, Instant to);

    Optional<LoginEvent> findFirstByUserIdAndDeviceKeyAndNetworkAndDisownedAtIsNullOrderByCreatedAtDesc(
            UUID userId, String deviceKey, String network);

    Optional<LoginEvent> findFirstByUserIdAndDeviceKeyAndDisownedAtIsNullOrderByCreatedAtDesc(UUID userId,
                                                                                               String deviceKey);

    Optional<LoginEvent> findFirstByUserIdAndMethodAndPlatformAndNetworkAndDisownedAtIsNullOrderByCreatedAtDesc(
            UUID userId, LoginMethod method, String platform, String network);

    @Modifying
    @Query(value = "delete from login_events where created_at < :before", nativeQuery = true)
    int deleteOlderThan(Instant before);
}
