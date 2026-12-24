package com.example.zolieapi.mapper;

import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.MessagePreviews;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.response.LinkPreviewResponse;
import com.example.zolieapi.dto.response.MediaItemResponse;
import com.example.zolieapi.dto.response.MessageReactionResponse;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.ReplyPreviewResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.model.Message;
import com.example.zolieapi.model.enums.MessageType;
import com.example.zolieapi.repository.MessageReactionRepository;
import com.example.zolieapi.repository.MessageReactionRepository.ReactionRow;
import com.example.zolieapi.repository.MessageRepository;
import com.example.zolieapi.service.MediaService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class MessageMapper {

    private static final String UNAVAILABLE = "Message unavailable";
    private static final int MAX_REPLY_PREVIEW = 100;

    private final MediaService mediaService;
    private final MessageReactionRepository reactionRepository;
    private final UserMapper userMapper;
    private final MessageRepository messageRepository;

    public MessageResponse toResponse(Message message) {
        return toResponses(List.of(message)).get(0);
    }

    public static String typeName(MessageType type) {
        return switch (type) {
            case POST_SHARE -> "shared_post";
            case REEL_SHARE -> "shared_reel";
            default -> Enums.value(type);
        };
    }

    public List<MessageResponse> toResponses(List<Message> messages) {
        if (messages.isEmpty()) {
            return List.of();
        }
        Map<UUID, MediaItemResponse> media = mediaService.items(messages.stream()
                .filter(message -> message.getUnsentAt() == null)
                .map(Message::getMediaId)
                .toList());
        Map<UUID, Message> originals = messageRepository.findAllById(messages.stream()
                        .map(Message::getReplyToMessageId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList()).stream()
                .collect(Collectors.toMap(Message::getId, Function.identity()));
        List<UUID> userIds = new ArrayList<>(messages.stream().map(Message::getSenderId).toList());
        originals.values().forEach(original -> userIds.add(original.getSenderId()));
        Map<UUID, UserSummaryResponse> senders = userMapper.summariesById(userIds);
        Map<UUID, List<MessageReactionResponse>> reactions = reactionRepository
                .findForMessages(messages.stream().map(Message::getId).toList()).stream()
                .collect(Collectors.groupingBy(ReactionRow::getMessageId, Collectors.mapping(
                        row -> new MessageReactionResponse(row.getUserId(), row.getEmoji()), Collectors.toList())));
        return messages.stream()
                .map(message -> {
                    boolean removed = message.getUnsentAt() != null;
                    return new MessageResponse(
                            message.getId(),
                            message.getConversationId(),
                            message.getSenderId(),
                            senders.get(message.getSenderId()),
                            message.getClientMessageId(),
                            typeName(message.getType()),
                            removed ? null : message.getText(),
                            removed ? null : media.get(message.getMediaId()),
                            removed ? null : message.getReplyToStoryId(),
                            removed ? null : message.getSharedPostId(),
                            removed ? null : message.getSharedReelId(),
                            removed ? List.of() : reactions.getOrDefault(message.getId(), List.of()),
                            message.getCreatedAt(),
                            removed || message.getReplyToMessageId() == null
                                    ? null
                                    : replyPreview(message.getReplyToMessageId(), originals, senders),
                            message.isForwarded(),
                            message.getEditedAt() != null,
                            message.getEditedAt(),
                            removed,
                            removed || message.getLinkUrl() == null
                                    ? null
                                    : new LinkPreviewResponse(message.getLinkUrl(), message.getLinkTitle(),
                                            message.getLinkDescription(), message.getLinkImageUrl()),
                            removed ? null : message.getStoryReaction(),
                            removed ? null : preview(message, media.get(message.getMediaId())));
                })
                .toList();
    }

    private static String preview(Message message, MediaItemResponse media) {
        return MessagePreviews.describe(message.getType(), media == null ? null : media.durationMs());
    }

    private ReplyPreviewResponse replyPreview(UUID originalId, Map<UUID, Message> originals,
                                              Map<UUID, UserSummaryResponse> senders) {
        Message original = originals.get(originalId);
        if (original == null || original.getDeletedAt() != null || original.getUnsentAt() != null) {
            return new ReplyPreviewResponse(originalId, null, null, null, UNAVAILABLE, true);
        }
        UserSummaryResponse sender = senders.get(original.getSenderId());
        return new ReplyPreviewResponse(original.getId(), original.getSenderId(),
                sender == null ? null : sender.displayName(), typeName(original.getType()),
                Texts.preview(original.getText(), MAX_REPLY_PREVIEW), false);
    }
}
