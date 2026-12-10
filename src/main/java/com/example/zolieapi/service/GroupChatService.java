package com.example.zolieapi.service;

import com.example.zolieapi.dto.request.CreateGroupRequest;
import com.example.zolieapi.dto.request.UpdateGroupRequest;
import com.example.zolieapi.dto.response.ConversationResponse;
import com.example.zolieapi.dto.response.GroupMemberResponse;
import java.util.List;
import java.util.UUID;

public interface GroupChatService {

    ConversationResponse create(UUID userId, CreateGroupRequest request);

    ConversationResponse update(UUID userId, UUID conversationId, UpdateGroupRequest request);

    List<GroupMemberResponse> listMembers(UUID userId, UUID conversationId);

    List<GroupMemberResponse> addMembers(UUID userId, UUID conversationId, List<UUID> userIds);

    void removeMember(UUID userId, UUID conversationId, UUID memberId);

    List<GroupMemberResponse> changeRole(UUID userId, UUID conversationId, UUID memberId, String role);

    void leave(UUID userId, UUID conversationId);
}
