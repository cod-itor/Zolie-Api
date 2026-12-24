package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.Pairs;
import com.example.zolieapi.common.Reactions;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.SendMessageRequest;
import com.example.zolieapi.dto.response.ConversationResponse;
import com.example.zolieapi.dto.response.CountResponse;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.ReadReceiptResponse;
import com.example.zolieapi.dto.response.ReadStateResponse;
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
import com.example.zolieapi.repository.RestrictionRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.ActivityTracker;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.ConversationService;
import com.example.zolieapi.service.HiddenWordsService;
import com.example.zolieapi.service.LinkPreviewService;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.VisibilityService;
import com.example.zolieapi.service.event.ConversationChangedEvent;
import com.example.zolieapi.service.event.ConversationReadEvent;
import com.example.zolieapi.service.event.LinkPreviewRequestedEvent;
import com.example.zolieapi.service.event.MessageDeliveredEvent;
import com.example.zolieapi.service.event.MessageRemovedEvent;
import com.example.zolieapi.service.event.MessageReactionEvent;
import com.example.zolieapi.service.event.MessageSentEvent;
import com.example.zolieapi.service.event.MessageUpdatedEvent;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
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

    private static final Set<String> FOLDERS = Set.of("inbox", "unread", "requests", "hidden_requests", "dating");
    private static final int MAX_QUERY = 50;
    private static final int MAX_TEXT = 2000;
    private static final int DEFAULT_MESSAGE_PAGE = 30;
    private static final Instant FAR_FUTURE = Instant.parse("9999-01-01T00:00:00Z");
    private static final Duration EDIT_WINDOW = Duration.ofMinutes(15);
    private static final Duration UNSEND_WINDOW = Duration.ofHours(1);
    private static final int MAX_PINNED = 5;
    private static final int MAX_FORWARD = 5;
    private static final int MIN_SEARCH = 2;
    private static final Set<MessageType> FORWARDABLE = Set.of(MessageType.TEXT, MessageType.IMAGE, MessageType.VOICE,
            MessageType.VIDEO, MessageType.POST_SHARE, MessageType.REEL_SHARE);
    private static final Set<MessageType> UNSENDABLE = Set.of(MessageType.TEXT, MessageType.IMAGE, MessageType.VOICE,
            MessageType.VIDEO, MessageType.POST_SHARE, MessageType.REEL_SHARE, MessageType.STORY_REPLY);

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
    private final LinkPreviewService linkPreviewService;
    private final RestrictionRepository restrictionRepository;
    private final HiddenWordsService hiddenWordsService;

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ConversationResponse> list(UUID userId, String folder, String query, String cursor,
                                                 Integer limit) {
        String normalized = folder == null ? "inbox" : folder.toLowerCase();
        if (!FOLDERS.contains(normalized)) {
            throw ApiException.invalid("folder must be one of: inbox, unread, requests, hidden_requests, dating");
        }
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        String text = Texts.clean(query, MAX_QUERY, "q");
        String pattern = text == null ? null : Texts.likePattern(text);
        boolean pinnedFirst = "inbox".equals(normalized) && pattern == null;
        List<Conversation> conversations = conversationRepository.findForUser(userId, normalized, pattern, pinnedFirst,
                from.time(), from.id(), size + 1);
        CursorPage<ConversationResponse> page = CursorPage.of(conversations, size,
                conversation -> new Cursor(sortTime(conversation), conversation.getId()),
                rows -> toResponses(userId, rows));
        if (!pinnedFirst || (cursor != null && !cursor.isBlank())) {
            return page;
        }
        List<Conversation> pinned = conversationRepository.findPinned(userId);
        if (pinned.isEmpty()) {
            return page;
        }
        List<ConversationResponse> items = new ArrayList<>(toResponses(userId, pinned));
        items.addAll(page.items());
        return new CursorPage<>(items, page.nextCursor());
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
        if (request.replyToMessageId() != null) {
            draft.setReplyToMessageId(requireReplyTarget(userId, access, request.replyToMessageId()).getId());
        }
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
            participant.setLastReadMessageId(lastReadMessageId != null
                    ? lastReadMessageId
                    : messageRepository.findFirstByConversationIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(conversationId)
                            .map(Message::getId).orElse(null));
        }
        if (participant.getDeliveredAt() == null || participant.getLastReadAt().isAfter(participant.getDeliveredAt())) {
            participant.setDeliveredAt(participant.getLastReadAt());
        }
        if (userRepository.findById(userId).map(User::isReadReceipts).orElse(true)) {
            eventPublisher.publishEvent(new ConversationReadEvent(conversationId, userId,
                    withoutRestricted(userId, recipientIds(conversationId, userId)), participant.getLastReadAt()));
        }
        return new ReadReceiptResponse(conversationId, userId, participant.getLastReadAt(), "read");
    }

    @Override
    @Transactional
    public void accept(UUID userId, UUID conversationId) {
        requireParticipant(userId, conversationId).setState(ParticipantState.INBOX);
        participantRepository.clearHiddenRequest(conversationId, userId);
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
    public Message deliverStoryReaction(UUID senderId, UUID recipientId, UUID storyId, String reaction) {
        Conversation conversation = findOrCreateRegular(senderId, recipientId);
        return store(Message.builder()
                .conversationId(conversation.getId())
                .senderId(senderId)
                .type(MessageType.STORY_REPLY)
                .text(reaction)
                .replyToStoryId(storyId)
                .storyReaction(reaction)
                .build(), conversation);
    }

    @Override
    @Transactional
    public void withdraw(UUID senderId, UUID messageId) {
        messageRepository.findById(messageId)
                .filter(message -> message.getSenderId().equals(senderId))
                .filter(message -> message.getDeletedAt() == null && message.getUnsentAt() == null)
                .ifPresent(message -> markUnsent(senderId, message));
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

    @Override
    @Transactional
    public MessageResponse edit(UUID userId, UUID messageId, String text) {
        Message message = requireOwnMessage(userId, messageId);
        if (message.getType() != MessageType.TEXT) {
            throw ApiException.rule("Only text messages can be edited.");
        }
        if (message.getCreatedAt().isBefore(Instant.now().minus(EDIT_WINDOW))) {
            throw ApiException.rule("A message can be edited for 15 minutes after it was sent.");
        }
        rateLimiter.check("message-edit", userId, 30, Duration.ofMinutes(1));
        String cleaned = Texts.required(text, MAX_TEXT, "text");
        Optional<String> previousUrl = linkPreviewService.firstUrl(message.getText());
        Optional<String> url = linkPreviewService.firstUrl(cleaned);
        message.setText(cleaned);
        message.setEditedAt(Instant.now());
        boolean urlChanged = !url.equals(previousUrl);
        if (urlChanged) {
            message.setLinkUrl(null);
            message.setLinkTitle(null);
            message.setLinkDescription(null);
            message.setLinkImageUrl(null);
        }
        messageRepository.saveAndFlush(message);
        eventPublisher.publishEvent(new MessageUpdatedEvent(message, viewersOf(message)));
        if (urlChanged) {
            url.ifPresent(link -> eventPublisher.publishEvent(new LinkPreviewRequestedEvent(message.getId(), link)));
        }
        return messageMapper.toResponse(message);
    }

    @Override
    @Transactional
    public void deleteMessage(UUID userId, UUID messageId, String scope) {
        String normalized = scope == null ? "me" : scope.trim().toLowerCase();
        switch (normalized) {
            case "everyone" -> unsend(userId, messageId);
            case "me" -> {
                Message message = requireReactable(userId, messageId);
                messageRepository.hide(messageId, userId);
                eventPublisher.publishEvent(new MessageRemovedEvent(message.getConversationId(), messageId,
                        List.of(userId), false));
            }
            default -> throw ApiException.invalid("for must be one of: me, everyone");
        }
    }

    @Override
    @Transactional
    public List<MessageResponse> forward(UUID userId, UUID messageId, List<UUID> conversationIds) {
        Message original = requireReactable(userId, messageId);
        if (original.getUnsentAt() != null || !FORWARDABLE.contains(original.getType())) {
            throw ApiException.rule("This message cannot be forwarded.");
        }
        List<UUID> targets = conversationIds.stream().filter(Objects::nonNull).distinct().toList();
        if (targets.isEmpty() || targets.size() > MAX_FORWARD) {
            throw ApiException.invalid("conversationIds must have 1 to " + MAX_FORWARD + " chats");
        }
        List<Access> accesses = targets.stream().map(id -> access(userId, id)).toList();
        for (Access access : accesses) {
            if (access.conversation().getType() == ConversationType.REGULAR) {
                requireAcceptsMessages(userId, access.otherUserId(), access.conversation().getId());
            }
            requireForwardable(userId, access, original);
        }
        List<Message> sent = new ArrayList<>();
        for (Access access : accesses) {
            rateLimiter.check("message", userId, 30, Duration.ofMinutes(1));
            access.me().setState(ParticipantState.INBOX);
            sent.add(store(Message.builder()
                    .conversationId(access.conversation().getId())
                    .senderId(userId)
                    .type(original.getType())
                    .text(original.getText())
                    .mediaId(original.getMediaId())
                    .sharedPostId(original.getSharedPostId())
                    .sharedReelId(original.getSharedReelId())
                    .forwarded(true)
                    .linkUrl(original.getLinkUrl())
                    .linkTitle(original.getLinkTitle())
                    .linkDescription(original.getLinkDescription())
                    .linkImageUrl(original.getLinkImageUrl())
                    .build(), access.conversation()));
        }
        return messageMapper.toResponses(sent);
    }

    @Override
    @Transactional
    public void setPinned(UUID userId, UUID conversationId, boolean pinned) {
        ConversationParticipant me = access(userId, conversationId).me();
        if (pinned == (me.getPinnedAt() != null)) {
            return;
        }
        if (pinned) {
            conversationRepository.lockPair("pin:" + userId);
            if (participantRepository.countPinned(userId) >= MAX_PINNED) {
                throw ApiException.rule("You can pin up to " + MAX_PINNED + " chats.");
            }
        }
        me.setPinnedAt(pinned ? Instant.now() : null);
        participantRepository.saveAndFlush(me);
        eventPublisher.publishEvent(new ConversationChangedEvent(conversationId, List.of(userId),
                pinned ? ConversationChangedEvent.PINNED : ConversationChangedEvent.UNPINNED));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<MessageResponse> search(UUID userId, UUID conversationId, String query, String cursor,
                                              Integer limit) {
        String text = Texts.clean(query, MAX_QUERY, "q");
        if (text == null || text.codePointCount(0, text.length()) < MIN_SEARCH) {
            throw ApiException.invalid("q must be at least " + MIN_SEARCH + " characters");
        }
        rateLimiter.check("message-search", userId, 30, Duration.ofMinutes(1));
        String pattern = Texts.likePattern(text);
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        List<Message> messages = conversationId == null
                ? messageRepository.searchMine(userId, pattern, from.time(), from.id(), size + 1)
                : messageRepository.searchInConversation(conversationId, userId,
                        visibleAfter(access(userId, conversationId).me()), pattern, from.time(), from.id(), size + 1);
        return CursorPage.of(messages, size, message -> new Cursor(message.getCreatedAt(), message.getId()),
                messageMapper::toResponses);
    }

    @Override
    @Transactional(readOnly = true)
    public CountResponse countUnreadConversations(UUID userId) {
        return new CountResponse(messageRepository.countUnreadConversations(userId));
    }

    @Override
    @Transactional
    public void markDelivered(UUID userId, UUID conversationId, UUID lastMessageId) {
        Access access = access(userId, conversationId);
        Instant upTo = lastMessageId == null
                ? Instant.now()
                : messageRepository.findById(lastMessageId)
                        .filter(message -> message.getConversationId().equals(conversationId))
                        .map(Message::getCreatedAt)
                        .orElseThrow(() -> ApiException.rule("The message does not belong to this conversation."));
        ConversationParticipant me = access.me();
        if (me.getDeliveredAt() != null && !upTo.isAfter(me.getDeliveredAt())) {
            return;
        }
        me.setDeliveredAt(upTo);
        if (userRepository.findById(userId).map(User::isReadReceipts).orElse(true)) {
            eventPublisher.publishEvent(new MessageDeliveredEvent(conversationId, userId,
                    withoutRestricted(userId, recipientIds(conversationId, userId)), upTo));
        }
    }

    private void unsend(UUID userId, UUID messageId) {
        Message message = requireOwnMessage(userId, messageId);
        if (!UNSENDABLE.contains(message.getType())) {
            throw ApiException.rule("This message cannot be removed.");
        }
        if (message.getCreatedAt().isBefore(Instant.now().minus(UNSEND_WINDOW))) {
            throw ApiException.rule("A message can be removed for everyone within 1 hour after it was sent.");
        }
        markUnsent(userId, message);
    }

    private void markUnsent(UUID userId, Message message) {
        message.setUnsentAt(Instant.now());
        message.setText(null);
        message.setMediaId(null);
        message.setSharedPostId(null);
        message.setSharedReelId(null);
        message.setReplyToStoryId(null);
        message.setStoryReaction(null);
        message.setLinkUrl(null);
        message.setLinkTitle(null);
        message.setLinkDescription(null);
        message.setLinkImageUrl(null);
        messageRepository.saveAndFlush(message);
        List<UUID> audience = new ArrayList<>(viewersOf(message));
        audience.add(userId);
        eventPublisher.publishEvent(new MessageRemovedEvent(message.getConversationId(), message.getId(), audience,
                true));
    }

    private Message requireOwnMessage(UUID userId, UUID messageId) {
        Message message = messageRepository.findById(messageId)
                .filter(found -> found.getDeletedAt() == null)
                .orElseThrow(ApiException::notFound);
        access(userId, message.getConversationId());
        if (!message.getSenderId().equals(userId)) {
            throw ApiException.forbidden();
        }
        if (message.getUnsentAt() != null) {
            throw ApiException.rule("This message was removed.");
        }
        return message;
    }

    private Message requireReplyTarget(UUID userId, Access access, UUID messageId) {
        Message target = messageRepository.findById(messageId)
                .filter(message -> message.getConversationId().equals(access.conversation().getId()))
                .filter(message -> message.getDeletedAt() == null && message.getUnsentAt() == null)
                .filter(message -> message.getCreatedAt().isAfter(visibleAfter(access.me())))
                .orElseThrow(() -> ApiException.rule("You can only reply to a message in this chat."));
        if (visibilityService.isBlockedBetween(userId, target.getSenderId())) {
            throw ApiException.rule("You can only reply to a message in this chat.");
        }
        return target;
    }

    private void requireForwardable(UUID userId, Access access, Message original) {
        UUID other = access.otherUserId();
        if (original.getSharedPostId() != null) {
            requireShareable(postRepository.findVisible(original.getSharedPostId(), userId).isPresent()
                    && (other == null || postRepository.findVisible(original.getSharedPostId(), other).isPresent()));
        }
        if (original.getSharedReelId() != null) {
            requireShareable(reelRepository.findVisible(original.getSharedReelId(), userId).isPresent()
                    && (other == null || reelRepository.findVisible(original.getSharedReelId(), other).isPresent()));
        }
    }

    private List<UUID> viewersOf(Message message) {
        return participantRepository
                .findRecipients(message.getConversationId(), message.getSenderId(), true, message.getCreatedAt()).stream()
                .map(RecipientRow::getUserId)
                .toList();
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
            case IMAGE, VOICE, VIDEO -> {
                requireField(request.mediaId(), "mediaId");
                MediaKind expected = switch (type) {
                    case VOICE -> MediaKind.AUDIO;
                    case VIDEO -> MediaKind.VIDEO;
                    default -> MediaKind.IMAGE;
                };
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
            case "video" -> MessageType.VIDEO;
            case "shared_post", "post_share" -> MessageType.POST_SHARE;
            case "shared_reel", "reel_share" -> MessageType.REEL_SHARE;
            default -> throw ApiException.invalid("type must be one of: text, image, voice, video, shared_post, shared_reel");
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
        if (message.getType() == MessageType.TEXT && message.getLinkUrl() == null) {
            linkPreviewService.firstUrl(message.getText()).ifPresent(url ->
                    eventPublisher.publishEvent(new LinkPreviewRequestedEvent(message.getId(), url)));
        }
        conversationRepository.touch(conversation.getId(), message.getCreatedAt());
        hideRequestWithHiddenWords(conversation, message);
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
                firstRequestRecipients(recipients, message),
                conversation.getTitle()));
        return message;
    }

    private Set<UUID> firstRequestRecipients(List<RecipientRow> recipients, Message message) {
        boolean anyPending = recipients.stream().anyMatch(row -> Boolean.TRUE.equals(row.getPending()));
        if (!anyPending || message.getType() == MessageType.SYSTEM
                || messageRepository.countByConversationIdAndSenderId(message.getConversationId(),
                        message.getSenderId()) != 1) {
            return Set.of();
        }
        return recipients.stream()
                .filter(row -> Boolean.TRUE.equals(row.getPending()) && !Boolean.TRUE.equals(row.getMuted()))
                .map(RecipientRow::getUserId)
                .collect(Collectors.toSet());
    }

    private void hideRequestWithHiddenWords(Conversation conversation, Message message) {
        if (conversation.getType() != ConversationType.REGULAR || message.getText() == null) {
            return;
        }
        UUID recipientId = Pairs.other(conversation.getUserAId(), conversation.getUserBId(), message.getSenderId());
        boolean pending = participantRepository.findById(new ParticipantId(conversation.getId(), recipientId))
                .map(recipient -> recipient.getState() == ParticipantState.REQUEST)
                .orElse(false);
        if (pending && hiddenWordsService.isHiddenFor(recipientId, message.getText())) {
            participantRepository.markHiddenRequest(conversation.getId(), recipientId);
        }
    }

    private List<UUID> withoutRestricted(UUID readerId, List<UUID> recipientIds) {
        if (recipientIds.isEmpty()) {
            return recipientIds;
        }
        Set<UUID> restricted = new HashSet<>(restrictionRepository.findRestrictedAmong(readerId, recipientIds));
        return recipientIds.stream().filter(recipientId -> !restricted.contains(recipientId)).toList();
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
        boolean recipientFollowsSender = visibilityService.isAcceptedFollower(otherUserId, userId)
                && !restrictionRepository.isRestricted(otherUserId, userId);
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
        List<ConversationParticipant> allParticipants = participantRepository.findAllInConversations(ids);
        Set<UUID> memberIds = new HashSet<>(otherIds);
        allParticipants.forEach(participant -> memberIds.add(participant.getId().getUserId()));
        memberIds.remove(userId);
        Set<UUID> restrictedMe = memberIds.isEmpty()
                ? Set.of()
                : new HashSet<>(restrictionRepository.findRestrictersAmong(userId, memberIds));
        Map<UUID, User> members = userRepository.findAllById(memberIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<UUID, Instant> lastActive = otherIds.stream()
                .filter(otherId -> !restrictedMe.contains(otherId))
                .map(members::get)
                .filter(Objects::nonNull)
                .filter(other -> viewerShowsStatus && other.isShowOnlineStatus() && other.getLastActiveAt() != null)
                .collect(Collectors.toMap(User::getId, User::getLastActiveAt, (first, second) -> first));
        Set<UUID> online = lastActive.entrySet().stream()
                .filter(entry -> ActivityTracker.isOnline(entry.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
        Map<UUID, List<ReadStateResponse>> readStates = allParticipants.stream()
                .filter(participant -> !participant.getId().getUserId().equals(userId))
                .filter(participant -> !restrictedMe.contains(participant.getId().getUserId()))
                .filter(participant -> Optional.ofNullable(members.get(participant.getId().getUserId()))
                        .map(User::isReadReceipts).orElse(false))
                .collect(Collectors.groupingBy(participant -> participant.getId().getConversationId(),
                        Collectors.mapping(participant -> new ReadStateResponse(participant.getId().getUserId(),
                                participant.getLastReadMessageId(), participant.getLastReadAt(),
                                participant.getDeliveredAt()), Collectors.toList())));
        Map<UUID, ConversationParticipant> participants = allParticipants.stream()
                .filter(participant -> participant.getId().getUserId().equals(userId))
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
                            conversation.getCreatedAt(),
                            participant.getPinnedAt() != null,
                            otherId == null ? null : lastActive.get(otherId),
                            readStates.getOrDefault(conversation.getId(), List.of()));
                })
                .toList();
    }

    private record Access(Conversation conversation, ConversationParticipant me, UUID otherUserId) {
    }
}
