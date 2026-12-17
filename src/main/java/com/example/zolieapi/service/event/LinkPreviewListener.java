package com.example.zolieapi.service.event;

import com.example.zolieapi.config.AsyncConfig;
import com.example.zolieapi.model.Message;
import com.example.zolieapi.repository.ConversationParticipantRepository;
import com.example.zolieapi.repository.ConversationParticipantRepository.RecipientRow;
import com.example.zolieapi.repository.MessageRepository;
import com.example.zolieapi.service.LinkPreviewService;
import com.example.zolieapi.service.LinkPreviewService.LinkPreview;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
public class LinkPreviewListener {

    private final LinkPreviewService linkPreviewService;
    private final MessageRepository messageRepository;
    private final ConversationParticipantRepository participantRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    @Async(AsyncConfig.LINK_PREVIEW_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onLinkPreviewRequested(LinkPreviewRequestedEvent event) {
        Optional<LinkPreview> preview = linkPreviewService.fetch(event.url());
        if (preview.isEmpty()) {
            return;
        }
        transactionTemplate.executeWithoutResult(status -> messageRepository.findById(event.messageId())
                .filter(message -> message.getDeletedAt() == null && message.getUnsentAt() == null)
                .filter(message -> message.getText() != null && message.getText().contains(event.url()))
                .ifPresent(message -> attach(message, preview.get())));
    }

    private void attach(Message message, LinkPreview preview) {
        message.setLinkUrl(preview.url());
        message.setLinkTitle(preview.title());
        message.setLinkDescription(preview.description());
        message.setLinkImageUrl(preview.imageUrl());
        messageRepository.saveAndFlush(message);
        eventPublisher.publishEvent(new MessageUpdatedEvent(message, participantRepository
                .findRecipients(message.getConversationId(), message.getSenderId(), true, message.getCreatedAt())
                .stream().map(RecipientRow::getUserId).toList()));
    }
}
