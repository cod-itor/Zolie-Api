package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.CreateGroupRequest;
import com.example.zolieapi.dto.request.UpdateGroupRequest;
import com.example.zolieapi.dto.response.ConversationResponse;
import com.example.zolieapi.dto.response.GroupMemberResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.Conversation;
import com.example.zolieapi.model.ConversationParticipant;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.AccountStatus;
import com.example.zolieapi.model.enums.ConversationType;
import com.example.zolieapi.model.enums.GroupRole;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.ParticipantState;
import com.example.zolieapi.model.id.ParticipantId;
import com.example.zolieapi.repository.ConversationParticipantRepository;
import com.example.zolieapi.repository.ConversationRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.ConversationService;
import com.example.zolieapi.service.GroupChatService;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.VisibilityService;
import com.example.zolieapi.service.event.ConversationChangedEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GroupChatServiceImpl implements GroupChatService {

    private static final int MAX_TITLE = 80;
    private static final int MAX_MEMBERS = 50;

    private final ConversationRepository conversationRepository;
    private final ConversationParticipantRepository participantRepository;
    private final UserRepository userRepository;
    private final ConversationService conversationService;
    private final VisibilityService visibilityService;
    private final MediaService mediaService;
    private final RateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final UserMapper userMapper;

    @Override
    @Transactional
    public ConversationResponse create(UUID userId, CreateGroupRequest request) {
        rateLimiter.check("group-create", userId, 10, Duration.ofDays(1));
        List<User> invited = requireInvitable(userId, request.memberIds());
        if (request.avatarMediaId() != null) {
            mediaService.requireUsable(userId, request.avatarMediaId(), MediaPurpose.PROFILE);
        }
        Conversation group = conversationRepository.saveAndFlush(Conversation.builder()
                .type(ConversationType.GROUP)
                .title(Texts.required(request.title(), MAX_TITLE, "title"))
                .avatarMediaId(request.avatarMediaId())
                .createdBy(userId)
                .build());
        participantRepository.save(ConversationParticipant.builder()
                .id(new ParticipantId(group.getId(), userId))
                .role(GroupRole.OWNER)
                .build());
        invited.forEach(member -> join(group.getId(), userId, member.getId(), null));
        participantRepository.flush();

        conversationService.postSystemMessage(group.getId(), userId, "created the group");
        publish(group.getId(), ConversationChangedEvent.CREATED);
        return conversationService.get(userId, group.getId());
    }

    @Override
    @Transactional
    public ConversationResponse update(UUID userId, UUID conversationId, UpdateGroupRequest request) {
        Conversation group = requireGroup(conversationId);
        requireManager(userId, conversationId);
        rateLimiter.check("group-manage", userId, 30, Duration.ofHours(1));
        String newTitle = request.title() == null ? null : Texts.required(request.title(), MAX_TITLE, "title");
        boolean renamed = newTitle != null && !newTitle.equals(group.getTitle());
        if (renamed) {
            group.setTitle(newTitle);
        }
        if (request.avatarMediaId() != null) {
            mediaService.requireUsable(userId, request.avatarMediaId(), MediaPurpose.PROFILE);
            group.setAvatarMediaId(request.avatarMediaId());
        }
        conversationRepository.saveAndFlush(group);
        if (renamed) {
            conversationService.postSystemMessage(conversationId, userId, "renamed the group to " + newTitle);
        }
        publish(conversationId, ConversationChangedEvent.UPDATED);
        return conversationService.get(userId, conversationId);
    }

    @Override
    @Transactional
    public List<GroupMemberResponse> listMembers(UUID userId, UUID conversationId) {
        requireGroup(conversationId);
        requireMember(userId, conversationId);
        ensureOwner(conversationId);
        return toResponses(participantRepository.findMembers(conversationId));
    }

    @Override
    @Transactional
    public List<GroupMemberResponse> addMembers(UUID userId, UUID conversationId, List<UUID> userIds) {
        requireGroup(conversationId);
        requireManager(userId, conversationId);
        rateLimiter.check("group-manage", userId, 30, Duration.ofHours(1));
        conversationRepository.lockPair("group:" + conversationId);
        List<UUID> existing = memberIds(conversationId);
        List<User> invited = requireInvitable(userId, userIds).stream()
                .filter(user -> !existing.contains(user.getId()))
                .toList();
        if (existing.size() + invited.size() > MAX_MEMBERS) {
            throw ApiException.rule("A group can have up to " + MAX_MEMBERS + " members.");
        }
        if (invited.isEmpty()) {
            return toResponses(participantRepository.findMembers(conversationId));
        }
        Instant now = Instant.now();
        invited.forEach(member -> join(conversationId, userId, member.getId(), now));
        participantRepository.flush();
        conversationService.postSystemMessage(conversationId, userId, "added " + usernames(invited));
        publish(conversationId, ConversationChangedEvent.MEMBERS_CHANGED);
        return toResponses(participantRepository.findMembers(conversationId));
    }

    @Override
    @Transactional
    public void removeMember(UUID userId, UUID conversationId, UUID memberId) {
        requireGroup(conversationId);
        conversationRepository.lockPair("group:" + conversationId);
        ConversationParticipant manager = requireManager(userId, conversationId);
        rateLimiter.check("group-manage", userId, 30, Duration.ofHours(1));
        if (userId.equals(memberId)) {
            throw ApiException.rule("Use leave to remove yourself from the group.");
        }
        ConversationParticipant member = requireMember(memberId, conversationId);
        boolean outranked = member.getRole() == GroupRole.OWNER
                || (member.getRole() == GroupRole.ADMIN && manager.getRole() != GroupRole.OWNER);
        if (outranked) {
            throw ApiException.forbidden();
        }
        participantRepository.delete(member);
        participantRepository.flush();
        conversationService.postSystemMessage(conversationId, userId, "removed " + usernameOf(memberId));
        publish(conversationId, ConversationChangedEvent.MEMBERS_CHANGED);
        eventPublisher.publishEvent(
                new ConversationChangedEvent(conversationId, List.of(memberId), ConversationChangedEvent.REMOVED));
    }

    @Override
    @Transactional
    public List<GroupMemberResponse> changeRole(UUID userId, UUID conversationId, UUID memberId, String role) {
        requireGroup(conversationId);
        ensureOwner(conversationId);
        if (requireMember(userId, conversationId).getRole() != GroupRole.OWNER) {
            throw ApiException.forbidden();
        }
        GroupRole parsed = Enums.require(GroupRole.class, role, "role");
        if (parsed == GroupRole.OWNER || userId.equals(memberId)) {
            throw ApiException.rule("role must be admin or member, and you cannot change your own role.");
        }
        requireMember(memberId, conversationId).setRole(parsed);
        participantRepository.flush();
        publish(conversationId, ConversationChangedEvent.MEMBERS_CHANGED);
        return toResponses(participantRepository.findMembers(conversationId));
    }

    @Override
    @Transactional
    public void leave(UUID userId, UUID conversationId) {
        Conversation group = requireGroup(conversationId);
        conversationRepository.lockPair("group:" + conversationId);
        ConversationParticipant member = requireMember(userId, conversationId);
        participantRepository.delete(member);
        participantRepository.flush();
        if (participantRepository.countMembers(conversationId) == 0) {
            conversationRepository.delete(group);
            return;
        }
        ensureOwner(conversationId);
        conversationService.postSystemMessage(conversationId, userId, "left the group");
        publish(conversationId, ConversationChangedEvent.MEMBERS_CHANGED);
    }

    private void join(UUID conversationId, UUID inviterId, UUID memberId, Instant hideHistoryBefore) {
        boolean followsInviter = visibilityService.isAcceptedFollower(memberId, inviterId);
        participantRepository.save(ConversationParticipant.builder()
                .id(new ParticipantId(conversationId, memberId))
                .state(followsInviter ? ParticipantState.INBOX : ParticipantState.REQUEST)
                .clearedAt(hideHistoryBefore)
                .build());
    }

    private List<User> requireInvitable(UUID inviterId, List<UUID> userIds) {
        List<UUID> ids = userIds.stream().distinct().filter(id -> !id.equals(inviterId)).toList();
        if (ids.isEmpty()) {
            throw ApiException.rule("Add at least one other person.");
        }
        if (ids.size() >= MAX_MEMBERS) {
            throw ApiException.rule("A group can have up to " + MAX_MEMBERS + " members.");
        }
        List<User> users = userRepository.findAllById(ids).stream()
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE)
                .filter(user -> !visibilityService.isBlockedBetween(inviterId, user.getId()))
                .toList();
        if (users.size() != ids.size()) {
            throw ApiException.rule("One or more people cannot be added.");
        }
        users.forEach(user -> {
            if (!visibilityService.allows(user.getWhoCanMessage(), user.getId(), inviterId)) {
                throw ApiException.rule("@" + user.getUsername() + " does not accept messages from you.");
            }
        });
        return users;
    }

    private Conversation requireGroup(UUID conversationId) {
        return conversationRepository.findById(conversationId)
                .filter(conversation -> conversation.getType() == ConversationType.GROUP)
                .orElseThrow(ApiException::notFound);
    }

    private ConversationParticipant requireMember(UUID userId, UUID conversationId) {
        return participantRepository.findById(new ParticipantId(conversationId, userId))
                .orElseThrow(ApiException::notFound);
    }

    private ConversationParticipant requireManager(UUID userId, UUID conversationId) {
        ensureOwner(conversationId);
        ConversationParticipant member = requireMember(userId, conversationId);
        if (member.getRole() == GroupRole.MEMBER) {
            throw ApiException.forbidden();
        }
        return member;
    }

    private void ensureOwner(UUID conversationId) {
        List<ConversationParticipant> members = participantRepository.findMembers(conversationId);
        if (members.isEmpty() || members.stream().anyMatch(member -> member.getRole() == GroupRole.OWNER)) {
            return;
        }
        members.stream()
                .min(Comparator.comparing((ConversationParticipant member) -> member.getState() != ParticipantState.INBOX)
                        .thenComparing(member -> member.getRole() != GroupRole.ADMIN)
                        .thenComparing(ConversationParticipant::getJoinedAt))
                .ifPresent(successor -> successor.setRole(GroupRole.OWNER));
        participantRepository.flush();
    }

    private List<UUID> memberIds(UUID conversationId) {
        return participantRepository.findMembers(conversationId).stream()
                .map(member -> member.getId().getUserId())
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private void publish(UUID conversationId, String event) {
        eventPublisher.publishEvent(new ConversationChangedEvent(conversationId, memberIds(conversationId), event));
    }

    private String usernames(List<User> users) {
        return users.stream().map(user -> "@" + user.getUsername()).collect(Collectors.joining(", "));
    }

    private String usernameOf(UUID userId) {
        return userRepository.findById(userId).map(user -> "@" + user.getUsername()).orElse("a member");
    }

    private List<GroupMemberResponse> toResponses(List<ConversationParticipant> members) {
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(
                members.stream().map(member -> member.getId().getUserId()).toList());
        return members.stream()
                .filter(member -> users.containsKey(member.getId().getUserId()))
                .map(member -> new GroupMemberResponse(users.get(member.getId().getUserId()),
                        Enums.value(member.getRole()), member.getState() == ParticipantState.REQUEST,
                        member.getJoinedAt()))
                .toList();
    }
}
