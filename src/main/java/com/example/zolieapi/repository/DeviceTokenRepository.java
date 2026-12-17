package com.example.zolieapi.repository;

import com.example.zolieapi.model.DeviceToken;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface DeviceTokenRepository extends JpaRepository<DeviceToken, UUID> {

    Optional<DeviceToken> findByToken(String token);

    List<DeviceToken> findByUserId(UUID userId);

    void deleteByUserIdAndToken(UUID userId, String token);

    @Modifying
    @Query("delete from DeviceToken d where d.userId = :userId")
    void deleteAllOfUser(UUID userId);
}
