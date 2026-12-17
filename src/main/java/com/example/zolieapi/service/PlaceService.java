package com.example.zolieapi.service;

import com.example.zolieapi.dto.response.PlaceDetailResponse;
import com.example.zolieapi.dto.response.PlaceResponse;
import com.example.zolieapi.dto.response.SaveResponse;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface PlaceService {

    List<PlaceResponse> search(String query);

    List<PlaceResponse> listPopular();

    PlaceResponse get(UUID placeId);

    PlaceDetailResponse detail(UUID viewerId, UUID placeId);

    SaveResponse save(UUID userId, UUID placeId);

    SaveResponse unsave(UUID userId, UUID placeId);

    List<PlaceResponse> listSaved(UUID userId);

    Map<UUID, PlaceResponse> byIds(Collection<UUID> placeIds);

    void requireExists(UUID placeId);

    List<PlaceResponse> favoritesOf(UUID userId);

    void replaceFavorites(UUID userId, List<UUID> placeIds);
}
