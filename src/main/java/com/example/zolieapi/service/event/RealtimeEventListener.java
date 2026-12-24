package com.example.zolieapi.service.event;

import com.example.zolieapi.common.Enums;
import com.example.zolieapi.config.AsyncConfig;
import com.example.zolieapi.common.PushMessages;
import com.example.zolieapi.common.MessagePreviews;
import com.example.zolieapi.dto.response.ConversationEventResponse;
import com.example.zolieapi.dto.response.DeliveryReceiptResponse;
import com.example.zolieapi.dto.response.MessageRemovedResponse;
import com.example.zolieapi.dto.response.MessageUpdatedResponse;
import com.example.zolieapi.dto.response.MessageReactionEventResponse;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.NotificationPushResponse;
import com.example.zolieapi.dto.response.NotificationResponse;
import com.example.zolieapi.dto.response.ReadReceiptResponse;
import com.example.zolieapi.mapper.MessageMapper;
import com.example.zolieapi.mapper.NotificationMapper;
import com.example.zolieapi.model.Conversation;
import com.example.zolieapi.model.Message;
import com.example.zolieapi.model.Notification;
import com.example.zolieapi.model.NotificationPreference;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.MessageType;
import com.example.zolieapi.model.enums.NotificationType;
import com.example.zolieapi.repository.NotificationPreferenceRepository;
import com.example.zolieapi.repository.ConversationRepository;
import com.example.zolieapi.repository.MediaAssetRepository;
import com.example.zolieapi.repository.NotificationRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.PushService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class RealtimeEventListener {

    private static final String MESSAGES_QUEUE = "/queue/messages";
    private static final String RECEIPTS_QUEUE = "/queue/receipts";
    private static final String REACTIONS_QUEUE = "/queue/reactions";
    private static final String CONVERSATIONS_QUEUE = "/queue/conversations";
    private static final String NOTIFICATIONS_QUEUE = "/queue/notifications";
    private static final String NEW_MESSAGE = "new_message";
    private static final String MESSAGE_REQUEST = "message_request";
    private static final String MESSAGE_UPDATED = "message_updated";
    private static final String MESSAGE_REMOVED = "message_removed";
    private static final String READ = "read";
    private static final String DELIVERED = "delivered";
    private static final int MAX_PREVIEW = 80;

    private final SimpMessagingTemplate messagingTemplate;
    private final SimpUserRegistry userRegistry;
    private final PushService pushService;
    private final UserRepository userRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final MessageMapper messageMapper;
    private final NotificationMapper notificationMapper;
    private final MediaService mediaService;
    private final MediaAssetRepository mediaAssetRepository;
    private final ConversationRepository conversationRepository;

    @Async(AsyncConfig.REALTIME_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onMessageSent(MessageSentEvent event) {
        Message message = event.message();
        MessageResponse response = messageMapper.toResponse(message);
        send(message.getSenderId(), MESSAGES_QUEUE, response);
        String senderName = displayName(message.getSenderId());
        Map<String, String> avatars = avatarData(message, event.groupTitle() != null);

        for (UUID recipientId : event.recipientIds()) {
            send(recipientId, MESSAGES_QUEUE, response);
            boolean requestPush = event.pendingFirstRecipientIds().contains(recipientId);
            boolean silent = message.getType() == MessageType.SYSTEM
                    || isConnected(recipientId)
                    || (event.mutedRecipientIds().contains(recipientId) && !requestPush)
                    || !allowsMessagePush(recipientId);
            if (silent) {
                continue;
            }
            Map<String, String> data = new HashMap<>(avatars);
            if (requestPush) {
                data.put("type", MESSAGE_REQUEST);
                data.put("conversationId", message.getConversationId().toString());
                data.put("title", senderName);
                data.put("body", "wants to send you a message");
                pushService.send(recipientId, data);
                continue;
            }
            data.put("type", NEW_MESSAGE);
            data.put("conversationId", message.getConversationId().toString());
            data.put("messageId", message.getId().toString());
            data.put("title", event.groupTitle() == null ? senderName : event.groupTitle());
            data.put("body", event.groupTitle() == null
                    ? preview(message, recipientId)
                    : senderName + ": " + preview(message, recipientId));
            pushService.send(recipientId, data);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageReaction(MessageReactionEvent event) {
        MessageReactionEventResponse response = new MessageReactionEventResponse(event.conversationId(),
                event.messageId(), event.userId(), event.emoji());
        send(event.userId(), REACTIONS_QUEUE, response);
        event.recipientIds().forEach(recipientId -> send(recipientId, REACTIONS_QUEUE, response));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onConversationRead(ConversationReadEvent event) {
        ReadReceiptResponse response =
                new ReadReceiptResponse(event.conversationId(), event.readerId(), event.readUpTo(), READ);
        event.recipientIds().forEach(recipientId -> send(recipientId, RECEIPTS_QUEUE, response));
    }

    @Async(AsyncConfig.REALTIME_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onMessageUpdated(MessageUpdatedEvent event) {
        Message message = event.message();
        MessageUpdatedResponse response = new MessageUpdatedResponse(MESSAGE_UPDATED, messageMapper.toResponse(message));
        send(message.getSenderId(), MESSAGES_QUEUE, response);
        event.recipientIds().forEach(recipientId -> send(recipientId, MESSAGES_QUEUE, response));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageRemoved(MessageRemovedEvent event) {
        MessageRemovedResponse response = new MessageRemovedResponse(MESSAGE_REMOVED, event.conversationId(),
                event.messageId(), event.forEveryone());
        event.recipientIds().forEach(recipientId -> send(recipientId, MESSAGES_QUEUE, response));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onMessageDelivered(MessageDeliveredEvent event) {
        DeliveryReceiptResponse response = new DeliveryReceiptResponse(DELIVERED, event.conversationId(),
                event.userId(), event.deliveredUpTo());
        event.recipientIds().forEach(recipientId -> send(recipientId, RECEIPTS_QUEUE, response));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onConversationChanged(ConversationChangedEvent event) {
        ConversationEventResponse response = new ConversationEventResponse(event.conversationId(), event.event());
        event.recipientIds().forEach(recipientId -> send(recipientId, CONVERSATIONS_QUEUE, response));
    }

    @Async(AsyncConfig.REALTIME_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onNotificationCreated(NotificationCreatedEvent event) {
        Notification notification = event.notification();
        UUID recipientId = notification.getRecipientId();
        NotificationResponse response = notificationMapper.toResponse(notification);
        long unreadCount = notificationRepository.countUnread(recipientId);
        send(recipientId, NOTIFICATIONS_QUEUE, new NotificationPushResponse(response, unreadCount));

        if (!event.pushAllowed()) {
            return;
        }
        Map<String, String> data = new HashMap<>();
        data.put("type", Enums.value(notification.getType()));
        data.put("notificationId", notification.getId().toString());
        if (notification.getTargetId() != null) {
            data.put("targetType", Enums.value(notification.getTargetType()));
            data.put("targetId", notification.getTargetId().toString());
        }
        data.put("title", notification.getActorId() == null ? "Zolie" : displayName(notification.getActorId()));
        data.put("body", PushMessages.body(notification.getType(), localeOf(recipientId)));
        pushService.send(recipientId, data);
    }

    private void send(UUID userId, String queue, Object payload) {
        messagingTemplate.convertAndSendToUser(userId.toString(), queue, payload);
    }

    private Map<String, String> avatarData(Message message, boolean group) {
        UUID senderPhoto = userRepository.findById(message.getSenderId()).map(User::getProfilePhotoId).orElse(null);
        UUID groupPhoto = group
                ? conversationRepository.findById(message.getConversationId()).map(Conversation::getAvatarMediaId).orElse(null)
                : null;
        List<UUID> mediaIds = new ArrayList<>();
        if (senderPhoto != null) {
            mediaIds.add(senderPhoto);
        }
        if (groupPhoto != null) {
            mediaIds.add(groupPhoto);
        }
        Map<UUID, String> urls = mediaIds.isEmpty() ? Map.of() : mediaService.urls(mediaIds);
        Map<String, String> data = new HashMap<>();
        data.put("senderId", message.getSenderId().toString());
        if (senderPhoto != null && urls.get(senderPhoto) != null) {
            data.put("senderAvatarUrl", urls.get(senderPhoto));
        }
        if (groupPhoto != null && urls.get(groupPhoto) != null) {
            data.put("groupAvatarUrl", urls.get(groupPhoto));
        }
        return data;
    }

    private boolean isConnected(UUID userId) {
        return userRegistry.getUser(userId.toString()) != null;
    }

    private boolean allowsMessagePush(UUID userId) {
        return preferenceRepository.findById(userId)
                .map(preference -> preference.isMessages() && !isPaused(preference))
                .orElse(true);
    }

    private boolean isPaused(NotificationPreference preference) {
        return preference.getPausedUntil() != null && preference.getPausedUntil().isAfter(Instant.now());
    }

    private String displayName(UUID userId) {
        return userRepository.findById(userId).map(User::getDisplayName).orElse("Zolie");
    }

    private String localeOf(UUID userId) {
        return userRepository.findById(userId).map(User::getLocale).orElse("en");
    }

    private String preview(Message message, UUID recipientId) {
        String text = message.getText();
        if (text == null || text.isBlank()) {
            Integer durationMs = message.getMediaId() == null ? null
                    : mediaAssetRepository.findById(message.getMediaId()).map(asset -> asset.getDurationMs()).orElse(null);
            String described = MessagePreviews.describe(message.getType(), durationMs);
            if (described != null) {
                return described;
            }
            return PushMessages.body(NotificationType.MESSAGE, localeOf(recipientId));
        }
        return text.codePointCount(0, text.length()) <= MAX_PREVIEW
                ? text
                : text.substring(0, text.offsetByCodePoints(0, MAX_PREVIEW)) + "…";
    }
}
