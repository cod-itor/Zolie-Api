package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.repository.RestrictionRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.RestrictService;
import com.example.zolieapi.service.VisibilityService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RestrictServiceImpl implements RestrictService {

    private static final String REQUEST = "request";
    private static final String INBOX = "inbox";

    private final RestrictionRepository restrictionRepository;
    private final UserRepository userRepository;
    private final VisibilityService visibilityService;
    private final UserMapper userMapper;

    @Override
    @Transactional
    public void restrict(UUID userId, UUID targetId) {
        if (userId.equals(targetId)) {
            throw ApiException.rule("You cannot restrict yourself.");
        }
        visibilityService.requireReachableUser(userId, targetId);
        if (restrictionRepository.insertIfAbsent(userId, targetId) == 1) {
            restrictionRepository.moveDirectChat(userId, targetId, REQUEST);
        }
    }

    @Override
    @Transactional
    public void unrestrict(UUID userId, UUID targetId) {
        if (restrictionRepository.deletePair(userId, targetId) == 1
                && visibilityService.isAcceptedFollower(userId, targetId)) {
            restrictionRepository.moveDirectChat(userId, targetId, INBOX);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<UserSummaryResponse> listRestricted(UUID userId, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        return CursorPage.of(userRepository.findRestrictedBy(userId, Cursor.decode(cursor).id(), size + 1), size,
                user -> Cursor.ofId(user.getId()), userMapper::toSummaries);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isRestricted(UUID restricterId, UUID restrictedId) {
        return restrictionRepository.isRestricted(restricterId, restrictedId);
    }
}
