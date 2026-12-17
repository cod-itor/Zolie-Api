package com.example.zolieapi.repository;

import com.example.zolieapi.model.Place;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PlaceRepository extends JpaRepository<Place, UUID> {

    List<Place> findTop20ByPopularTrueOrderByNameEnAsc();

    @Query(value = """
            select p.* from places p
            where p.name_en ilike :pattern escape '\\' or p.name_km ilike :pattern escape '\\'
            order by p.is_popular desc, p.name_en limit :limit
            """, nativeQuery = true)
    List<Place> search(String pattern, int limit);

    @Query(value = """
            select f.user_id as userId, p.id as id, p.type as type, p.name_en as nameEn, p.name_km as nameKm,
                   p.is_popular as popular
            from user_favorite_places f join places p on p.id = f.place_id
            where f.user_id in (:userIds) order by f.user_id, f.position
            """, nativeQuery = true)
    List<FavoriteRow> findFavorites(Collection<UUID> userIds);

    @Modifying
    @Query(value = "delete from user_favorite_places where user_id = :userId", nativeQuery = true)
    void deleteFavorites(UUID userId);

    @Modifying
    @Query(value = "insert into user_favorite_places (user_id, place_id, position) values (:userId, :placeId, :position)",
            nativeQuery = true)
    void addFavorite(UUID userId, UUID placeId, int position);

    @Modifying
    @Query(value = "insert into saved_places (user_id, place_id) values (:userId, :placeId) on conflict do nothing",
            nativeQuery = true)
    int insertSave(UUID userId, UUID placeId);

    @Modifying
    @Query(value = "delete from saved_places where user_id = :userId and place_id = :placeId", nativeQuery = true)
    int deleteSave(UUID userId, UUID placeId);

    @Query(value = "select count(*) from saved_places where user_id = :userId", nativeQuery = true)
    long countSaved(UUID userId);

    @Query(value = """
            select p.* from saved_places s join places p on p.id = s.place_id
            where s.user_id = :userId order by s.created_at desc, p.id limit :limit
            """, nativeQuery = true)
    List<Place> findSaved(UUID userId, int limit);

    @Query(value = """
            select st_y(p.location::geometry) as latitude, st_x(p.location::geometry) as longitude,
                   (select count(*) from posts po join users a on a.id = po.author_id
                    where po.place_id = p.id and po.deleted_at is null and po.visibility = 'public'
                      and a.account_type = 'public' and a.status = 'active' and a.deleted_at is null) as postCount,
                   (select count(*) from saved_places s where s.place_id = p.id) as saveCount,
                   exists (select 1 from saved_places s where s.place_id = p.id and s.user_id = :viewer) as savedByMe
            from places p where p.id = :placeId
            """, nativeQuery = true)
    Optional<PlaceStatsRow> findStats(UUID placeId, UUID viewer);

    interface PlaceStatsRow {

        Double getLatitude();

        Double getLongitude();

        long getPostCount();

        long getSaveCount();

        Boolean getSavedByMe();
    }

    interface FavoriteRow {

        UUID getUserId();

        UUID getId();

        String getType();

        String getNameEn();

        String getNameKm();

        Boolean getPopular();
    }
}
