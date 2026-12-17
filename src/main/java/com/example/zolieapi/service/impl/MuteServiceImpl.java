package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.request.MuteRequest;
import com.example.zolieapi.dto.response.MuteResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.Mute;
import com.example.zolieapi.model.id.MuteId;
import com.example.zolieapi.repository.MuteRepository;
import com.example.zolieapi.service.MuteService;
import com.example.zolieapi.service.VisibilityService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MuteServiceImpl implements MuteService {

    private final MuteRepository muteRepository;
    private final VisibilityService visibilityService;
    private final UserMapper userMapper;

    @Override
    @Transactional
    public MuteResponse mute(UUID userId, UUID targetId, MuteRequest request) {
        if (userId.equals(targetId)) {
            throw ApiException.rule("You cannot mute yourself.");
        }
        visibilityService.requireReachableUser(userId, targetId);
        boolean muteAll = request == null
                || (request.posts() == null && request.stories() == null && request.notes() == null);
        boolean posts = muteAll || Boolean.TRUE.equals(request.posts());
        boolean stories = muteAll || Boolean.TRUE.equals(request.stories());
        boolean notes = muteAll || Boolean.TRUE.equals(request.notes());
        MuteId id = new MuteId(userId, targetId);
        if (!posts && !stories && !notes) {
            muteRepository.findById(id).ifPresent(muteRepository::delete);
            return new MuteResponse(userMapper.summariesById(List.of(targetId)).get(targetId), false, false, false, null);
        }
        Mute mute = muteRepository.findById(id).orElseGet(() -> Mute.builder().id(id).build());
        mute.setMutePosts(posts);
        mute.setMuteStories(stories);
        mute.setMuteNotes(notes);
        return toResponses(List.of(muteRepository.saveAndFlush(mute))).get(0);
    }

    @Override
    @Transactional
    public void unmute(UUID userId, UUID targetId) {
        muteRepository.findById(new MuteId(userId, targetId)).ifPresent(muteRepository::delete);
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<MuteResponse> listMuted(UUID userId, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return CursorPage.of(muteRepository.findPage(userId, from.time(), from.id(), size + 1), size,
                mute -> new Cursor(mute.getCreatedAt(), mute.getId().getMutedId()), this::toResponses);
    }

    private List<MuteResponse> toResponses(List<Mute> mutes) {
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(
                mutes.stream().map(mute -> mute.getId().getMutedId()).toList());
        return mutes.stream()
                .map(mute -> new MuteResponse(users.get(mute.getId().getMutedId()), mute.isMutePosts(),
                        mute.isMuteStories(), mute.isMuteNotes(), mute.getCreatedAt()))
                .toList();
    }
}
