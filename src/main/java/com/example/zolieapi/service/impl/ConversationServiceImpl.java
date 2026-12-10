package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.Pairs;
import com.example.zolieapi.common.Reactions;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.SendMessageRequest;
import com.example.zolieapi.dto.response.ConversationResponse;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.ReadReceiptResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.mapper.MessageMapper;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.Conversation;
import com.example.zolieapi.model.ConversationParticipant;
import com.example.zolieapi.model.Match;
import com.example.zolieapi.model.Message;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.ConversationType;
import com.example.zolieapi.model.enums.MatchStatus;
import com.example.zolieapi.model.enums.MediaKind;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.MessageType;
import com.example.zolieapi.model.enums.ParticipantState;
import com.example.zolieapi.model.id.ParticipantId;
import com.example.zolieapi.repository.ConversationParticipantRepository;
import com.example.zolieapi.repository.ConversationParticipantRepository.MemberCountRow;
import com.example.zolieapi.repository.ConversationParticipantRepository.RecipientRow;
import com.example.zolieapi.repository.ConversationRepository;
import com.example.zolieapi.repository.MatchRepository;
import com.example.zolieapi.repository.MessageReactionRepository;
import com.example.zolieapi.repository.MessageRepository;
import com.example.zolieapi.repository.MessageRepository.UnreadRow;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.ActivityTracker;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.ConversationService;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.VisibilityService;
import com.example.zolieapi.service.event.ConversationReadEvent;
import com.example.zolieapi.service.event.MessageReactionEvent;
import com.example.zolieapi.service.event.MessageSentEvent;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ConversationServiceImpl implements ConversationService {

    private static final Set<String> FOLDERS = Set.of("inbox", "unread", "requests", "dating");
    private static final int MAX_QUERY = 50;
    private static final int MAX_TEXT = 2000;
    private static final int DEFAULT_MESSAGE_PAGE = 30;
    private static final Instant FAR_FUTURE = Instant.parse("9999-01-01T00:00:00Z");

    private final ConversationRepository conversationRepository;
    private final ConversationParticipantRepository participantRepository;
    private final MessageRepository messageRepository;
    private final MessageReactionRepository reactionRepository;
    private final MatchRepository matchRepository;
    private final PostRepository postRepository;
    private final ReelRepository reelRepository;
    private final UserRepository userRepository;
    private final VisibilityService visibilityService;
    private final MediaService mediaService;
    private final RateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final MessageMapper messageMapper;
    private final UserMapper userMapper;
    private final EntityManager entityManager;

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ConversationResponse> list(UUID userId, String folder, String query, String cursor,
                                                 Integer limit) {
        String normalized = folder == null ? "inbox" : folder.toLowerCase();
        if (!FOLDERS.contains(normalized)) {
            throw ApiException.invalid("folder must be one of: inbox, unread, requests, dating");
        }
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        String text = Texts.clean(query, MAX_QUERY, "q");
        String pattern = text == null ? null : Texts.likePattern(text);
        List<Conversation> conversations =
                conversationRepository.findForUser(userId, normalized, pattern, from.time(), from.id(), size + 1);
        return CursorPage.of(conversations, size,
                conversation -> new Cursor(sortTime(conversation), conversation.getId()),
                page -> toResponses(userId, page));
    }

    @Override
    @Transactional(readOnly = true)
    public ConversationResponse get(UUID userId, UUID conversationId) {
        return toResponses(userId, List.of(access(userId, conversationId).conversation())).get(0);
    }

    @Override
    @Transactional
    public ConversationResponse open(UUID userId, UUID otherUserId) {
        if (userId.equals(otherUserId)) {
            throw ApiException.rule("You cannot message yourself.");
        }
        User other = visibilityService.requireReachableUser(userId, otherUserId);
        boolean alreadyOpen = conversationRepository
                .findRegular(Pairs.first(userId, otherUserId), Pairs.second(userId, otherUserId)).isPresent();
        if (!alreadyOpen && !visibilityService.allows(other.getWhoCanMessage(), otherUserId, userId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This person does not accept messages from you.");
        }
        Conversation conversation = findOrCreateRegular(userId, otherUserId);
        return toResponses(userId, List.of(conversation)).get(0);
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<MessageResponse> listMessages(UUID userId, UUID conversationId, String before, Integer limit) {
        Access access = access(userId, conversationId);
        int size = limit == null ? DEFAULT_MESSAGE_PAGE : CursorPage.limit(limit);
        Cursor from = Cursor.decode(before);
        List<Message> messages = messageRepository.findPage(conversationId, userId, visibleAfter(access.me()),
                from.time(), from.id(), size + 1);
        return CursorPage.of(messages, size, message -> new Cursor(message.getCreatedAt(), message.getId()),
                messageMapper::toResponses);
    }

    @Override
    @Transactional
    public MessageResponse send(UUID userId, UUID conversationId, SendMessageRequest request) {
        if (request.clientMessageId() != null) {
            conversationRepository.lockPair("message:" + userId + ":" + request.clientMessageId());
            Optional<Message> existing =
                    messageRepository.findBySenderIdAndClientMessageId(userId, request.clientMessageId());
            if (existing.isPresent()) {
                return messageMapper.toResponse(existing.get());
            }
        }
        rateLimiter.check("message", userId, 30, Duration.ofMinutes(1));
        Access access = access(userId, conversationId);
        if (access.conversation().getType() == ConversationType.REGULAR) {
            requireAcceptsMessages(userId, access.otherUserId(), conversationId);
        }
        Message draft = buildMessage(userId, access, request);
        access.me().setState(ParticipantState.INBOX);
        return messageMapper.toResponse(store(draft, access.conversation()));
    }

    @Override
    @Transactional
    public ReadReceiptResponse markRead(UUID userId, UUID conversationId, UUID lastReadMessageId) {
        Access access = access(userId, conversationId);
        ConversationParticipant participant = access.me();
        Instant readUpTo = lastReadMessageId == null
                ? Instant.now()
                : messageRepository.findById(lastReadMessageId)
                        .filter(message -> message.getConversationId().equals(conversationId))
                        .map(Message::getCreatedAt)
                        .orElseThrow(() -> ApiException.rule("The message does not belong to this conversation."));
        if (participant.getLastReadAt() == null || readUpTo.isAfter(participant.getLastReadAt())) {
            participant.setLastReadAt(readUpTo);
        }
        if (userRepository.findById(userId).map(User::isReadReceipts).orElse(true)) {
            eventPublisher.publishEvent(new ConversationReadEvent(conversationId, userId,
                    recipientIds(conversationId, userId), participant.getLastReadAt()));
        }
        return new ReadReceiptResponse(conversationId, userId, participant.getLastReadAt());
    }

    @Override
    @Transactional
    public void accept(UUID userId, UUID conversationId) {
        requireParticipant(userId, conversationId).setState(ParticipantState.INBOX);
    }

    @Override
    @Transactional
    public void clear(UUID userId, UUID conversationId) {
        ConversationParticipant participant = requireParticipant(userId, conversationId);
        participant.setClearedAt(Instant.now());
        participant.setLastReadAt(Instant.now());
    }

    @Override
    @Transactional
    public void setMuted(UUID userId, UUID conversationId, boolean muted) {
        requireParticipant(userId, conversationId).setMuted(muted);
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<MessageResponse> listMedia(UUID userId, UUID conversationId, String cursor, Integer limit) {
        Access access = access(userId, conversationId);
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        List<Message> messages = messageRepository.findMediaPage(conversationId, userId, visibleAfter(access.me()),
                from.time(), from.id(), size + 1);
        return CursorPage.of(messages, size, message -> new Cursor(message.getCreatedAt(), message.getId()),
                messageMapper::toResponses);
    }

    @Override
    @Transactional
    public MessageResponse react(UUID userId, UUID messageId, String emoji) {
        Message message = requireReactable(userId, messageId);
        rateLimiter.check("message-reaction", userId, 60, Duration.ofMinutes(1));
        String cleaned = Reactions.require(emoji);
        reactionRepository.upsert(messageId, userId, cleaned);
        publishReaction(userId, message, cleaned);
        return messageMapper.toResponse(message);
    }

    @Override
    @Transactional
    public MessageResponse removeReaction(UUID userId, UUID messageId) {
        Message message = requireReactable(userId, messageId);
        reactionRepository.delete(messageId, userId);
        publishReaction(userId, message, null);
        return messageMapper.toResponse(message);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> recipientsOf(UUID userId, UUID conversationId) {
        access(userId, conversationId);
        return recipientIds(conversationId, userId);
    }

    @Override
    @Transactional
    public Message deliverDirect(UUID senderId, UUID recipientId, MessageType type, String text, UUID storyId) {
        Conversation conversation = findOrCreateRegular(senderId, recipientId);
        Message draft = Message.builder()
                .conversationId(conversation.getId())
                .senderId(senderId)
                .type(type)
                .text(text)
                .replyToStoryId(storyId)
                .build();
        return store(draft, conversation);
    }

    @Override
    @Transactional
    public UUID openDating(UUID matchId, UUID firstUserId, UUID secondUserId) {
        Optional<Conversation> existing = conversationRepository.findByMatchId(matchId);
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        Conversation conversation = conversationRepository.save(Conversation.builder()
                .type(ConversationType.DATING)
                .userAId(Pairs.first(firstUserId, secondUserId))
                .userBId(Pairs.second(firstUserId, secondUserId))
                .matchId(matchId)
                .build());
        saveParticipant(conversation.getId(), firstUserId, ParticipantState.INBOX);
        saveParticipant(conversation.getId(), secondUserId, ParticipantState.INBOX);
        return conversation.getId();
    }

    @Override
    @Transactional
    public void addIntro(UUID conversationId, UUID senderId, String text) {
        Message message = messageRepository.saveAndFlush(Message.builder()
                .conversationId(conversationId)
                .senderId(senderId)
                .type(MessageType.INTRO)
                .text(text)
                .build());
        conversationRepository.touch(conversationId, message.getCreatedAt());
    }

    @Override
    @Transactional
    public void postSystemMessage(UUID conversationId, UUID actorId, String text) {
        Conversation conversation = conversationRepository.findById(conversationId).orElseThrow(ApiException::notFound);
        store(Message.builder()
                .conversationId(conversationId)
                .senderId(actorId)
                .type(MessageType.SYSTEM)
                .text(text)
                .build(), conversation);
    }

    private Access access(UUID userId, UUID conversationId) {
        ConversationParticipant me = requireParticipant(userId, conversationId);
        Conversation conversation = conversationRepository.findById(conversationId).orElseThrow(ApiException::notFound);
        if (conversation.getType() == ConversationType.GROUP) {
            return new Access(conversation, me, null);
        }
        if (conversation.getType() == ConversationType.DATING) {
            requireActiveMatch(conversation);
        }
        UUID otherUserId = Pairs.other(conversation.getUserAId(), conversation.getUserBId(), userId);
        if (visibilityService.isBlockedBetween(userId, otherUserId)) {
            throw ApiException.notFound();
        }
        return new Access(conversation, me, otherUserId);
    }

    private void requireActiveMatch(Conversation conversation) {
        boolean active = matchRepository.findById(conversation.getMatchId())
                .map(Match::getStatus)
                .filter(status -> status == MatchStatus.ACTIVE)
                .isPresent();
        if (!active) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This match has ended.");
        }
    }

    private Message buildMessage(UUID userId, Access access, SendMessageRequest request) {
        MessageType type = parseType(request.type());
        Message.MessageBuilder message = Message.builder()
                .conversationId(access.conversation().getId())
                .senderId(userId)
                .type(type)
                .clientMessageId(request.clientMessageId())
                .text(Texts.clean(request.text(), MAX_TEXT, "text"));
        switch (type) {
            case TEXT -> Texts.required(request.text(), MAX_TEXT, "text");
            case IMAGE, VOICE -> {
                requireField(request.mediaId(), "mediaId");
                MediaKind expected = type == MessageType.VOICE ? MediaKind.AUDIO : MediaKind.IMAGE;
                if (mediaService.requireUsable(userId, request.mediaId(), MediaPurpose.CHAT).getKind() != expected) {
                    throw ApiException.rule("The file does not match the message type.");
                }
                message.mediaId(request.mediaId());
            }
            case POST_SHARE -> {
                requireField(request.sharedPostId(), "sharedPostId");
                requireShareable(postRepository.findVisible(request.sharedPostId(), userId).isPresent()
                        && (access.otherUserId() == null
                        || postRepository.findVisible(request.sharedPostId(), access.otherUserId()).isPresent()));
                message.sharedPostId(request.sharedPostId());
            }
            case REEL_SHARE -> {
                requireField(request.sharedReelId(), "sharedReelId");
                requireShareable(reelRepository.findVisible(request.sharedReelId(), userId).isPresent()
                        && (access.otherUserId() == null
                        || reelRepository.findVisible(request.sharedReelId(), access.otherUserId()).isPresent()));
                message.sharedReelId(request.sharedReelId());
            }
            default -> throw ApiException.invalid("type is not allowed");
        }
        return message.build();
    }

    private MessageType parseType(String type) {
        if (type == null || type.isBlank()) {
            return MessageType.TEXT;
        }
        return switch (type.trim().toLowerCase()) {
            case "text" -> MessageType.TEXT;
            case "image" -> MessageType.IMAGE;
            case "voice" -> MessageType.VOICE;
            case "shared_post", "post_share" -> MessageType.POST_SHARE;
            case "shared_reel", "reel_share" -> MessageType.REEL_SHARE;
            default -> throw ApiException.invalid("type must be one of: text, image, voice, shared_post, shared_reel");
        };
    }

    private void requireField(UUID value, String field) {
        if (value == null) {
            throw ApiException.invalid(field + " is required for this message type");
        }
    }

    private void requireShareable(boolean visible) {
        if (!visible) {
            throw ApiException.rule("This cannot be shared in this chat.");
        }
    }

    private void requireAcceptsMessages(UUID senderId, UUID recipientId, UUID conversationId) {
        boolean pendingRequest = participantRepository.findById(new ParticipantId(conversationId, recipientId))
                .map(recipient -> recipient.getState() == ParticipantState.REQUEST)
                .orElse(false);
        if (!pendingRequest) {
            return;
        }
        User recipient = visibilityService.requireActiveUser(recipientId);
        if (!visibilityService.allows(recipient.getWhoCanMessage(), recipientId, senderId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This person does not accept messages from you.");
        }
    }

    private Message requireReactable(UUID userId, UUID messageId) {
        Message message = messageRepository.findById(messageId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(ApiException::notFound);
        Access access = access(userId, message.getConversationId());
        boolean hidden = !message.getCreatedAt().isAfter(visibleAfter(access.me()))
                || visibilityService.isBlockedBetween(userId, message.getSenderId());
        if (hidden) {
            throw ApiException.notFound();
        }
        return message;
    }

    private void publishReaction(UUID userId, Message message, String emoji) {
        List<UUID> recipients = participantRepository
                .findRecipients(message.getConversationId(), userId, false, message.getCreatedAt()).stream()
                .map(RecipientRow::getUserId)
                .toList();
        eventPublisher.publishEvent(new MessageReactionEvent(message.getConversationId(), message.getId(), userId,
                recipients, emoji));
    }

    private Message store(Message draft, Conversation conversation) {
        Message message = messageRepository.saveAndFlush(draft);
        conversationRepository.touch(conversation.getId(), message.getCreatedAt());
        if (entityManager.contains(conversation)) {
            entityManager.refresh(conversation);
        }
        boolean group = conversation.getType() == ConversationType.GROUP;
        List<RecipientRow> recipients = participantRepository.findRecipients(conversation.getId(),
                message.getSenderId(), !group, FAR_FUTURE);
        eventPublisher.publishEvent(new MessageSentEvent(
                message,
                recipients.stream().map(RecipientRow::getUserId).toList(),
                recipients.stream()
                        .filter(row -> Boolean.TRUE.equals(row.getMuted()) || Boolean.TRUE.equals(row.getPending()))
                        .map(RecipientRow::getUserId)
                        .collect(Collectors.toSet()),
                conversation.getTitle()));
        return message;
    }

    private List<UUID> recipientIds(UUID conversationId, UUID senderId) {
        return participantRepository.findRecipients(conversationId, senderId, false, FAR_FUTURE).stream()
                .map(RecipientRow::getUserId)
                .toList();
    }

    private Conversation findOrCreateRegular(UUID userId, UUID otherUserId) {
        UUID userA = Pairs.first(userId, otherUserId);
        UUID userB = Pairs.second(userId, otherUserId);
        conversationRepository.lockPair("chat:" + userA + ":" + userB);
        Optional<Conversation> existing = conversationRepository.findRegular(userA, userB);
        if (existing.isPresent()) {
            return existing.get();
        }
        Conversation conversation = conversationRepository.save(Conversation.builder()
                .type(ConversationType.REGULAR)
                .userAId(userA)
                .userBId(userB)
                .build());
        boolean recipientFollowsSender = visibilityService.isAcceptedFollower(otherUserId, userId);
        saveParticipant(conversation.getId(), userId, ParticipantState.INBOX);
        saveParticipant(conversation.getId(), otherUserId,
                recipientFollowsSender ? ParticipantState.INBOX : ParticipantState.REQUEST);
        return conversation;
    }

    private void saveParticipant(UUID conversationId, UUID userId, ParticipantState state) {
        participantRepository.save(ConversationParticipant.builder()
                .id(new ParticipantId(conversationId, userId))
                .state(state)
                .build());
    }

    private ConversationParticipant requireParticipant(UUID userId, UUID conversationId) {
        return participantRepository.findById(new ParticipantId(conversationId, userId))
                .orElseThrow(ApiException::notFound);
    }

    private Instant visibleAfter(ConversationParticipant participant) {
        return participant.getClearedAt() == null ? Instant.EPOCH : participant.getClearedAt();
    }

    private Instant sortTime(Conversation conversation) {
        return conversation.getLastMessageAt() != null ? conversation.getLastMessageAt() : conversation.getCreatedAt();
    }

    private UUID otherUserId(Conversation conversation, UUID userId) {
        return conversation.getType() == ConversationType.GROUP
                ? null
                : Pairs.other(conversation.getUserAId(), conversation.getUserBId(), userId);
    }

    private List<ConversationResponse> toResponses(UUID userId, List<Conversation> conversations) {
        if (conversations.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = conversations.stream().map(Conversation::getId).toList();
        List<UUID> otherIds = conversations.stream()
                .map(conversation -> otherUserId(conversation, userId))
                .filter(Objects::nonNull)
                .toList();
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(otherIds);
        boolean viewerShowsStatus = userRepository.findById(userId).map(User::isShowOnlineStatus).orElse(false);
        Set<UUID> online = userRepository.findAllById(otherIds).stream()
                .filter(other -> viewerShowsStatus && other.isShowOnlineStatus()
                        && ActivityTracker.isOnline(other.getLastActiveAt()))
                .map(User::getId)
                .collect(Collectors.toSet());
        Map<UUID, ConversationParticipant> participants = participantRepository.findForUser(userId, ids).stream()
                .collect(Collectors.toMap(participant -> participant.getId().getConversationId(), Function.identity()));
        Map<UUID, Long> memberCounts = participantRepository.countMembers(ids).stream()
                .collect(Collectors.toMap(MemberCountRow::getConversationId, MemberCountRow::getTotal));
        Map<UUID, String> avatars = mediaService.urls(conversations.stream().map(Conversation::getAvatarMediaId).toList());
        Map<UUID, Long> unread = messageRepository.countUnread(userId, ids).stream()
                .collect(Collectors.toMap(UnreadRow::getConversationId, UnreadRow::getTotal));
        Map<UUID, MessageResponse> latest = messageMapper.toResponses(messageRepository.findLatest(userId, ids)).stream()
                .collect(Collectors.toMap(MessageResponse::conversationId, Function.identity()));

        return conversations.stream()
                .map(conversation -> {
                    ConversationParticipant participant = participants.get(conversation.getId());
                    UUID otherId = otherUserId(conversation, userId);
                    boolean group = conversation.getType() == ConversationType.GROUP;
                    return new ConversationResponse(
                            conversation.getId(),
                            Enums.value(conversation.getType()),
                            otherId == null ? null : users.get(otherId),
                            otherId != null && online.contains(otherId),
                            conversation.getTitle(),
                            avatars.get(conversation.getAvatarMediaId()),
                            memberCounts.getOrDefault(conversation.getId(), 0L),
                            group ? Enums.value(participant.getRole()) : null,
                            latest.get(conversation.getId()),
                            unread.getOrDefault(conversation.getId(), 0L),
                            participant.getState() == ParticipantState.REQUEST,
                            participant.isMuted(),
                            conversation.getMatchId(),
                            conversation.getLastMessageAt(),
                            conversation.getCreatedAt());
                })
                .toList();
    }

    private record Access(Conversation conversation, ConversationParticipant me, UUID otherUserId) {
    }
}
