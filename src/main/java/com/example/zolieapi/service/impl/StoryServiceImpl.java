package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.Reactions;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.CreateStoryRequest;
import com.example.zolieapi.dto.request.StickerAnswerRequest;
import com.example.zolieapi.dto.request.StickerRequest;
import com.example.zolieapi.dto.response.MessageResponse;
import com.example.zolieapi.dto.response.StickerAnswerResponse;
import com.example.zolieapi.dto.response.StickerAnswersResponse;
import com.example.zolieapi.dto.response.StickerResponse;
import com.example.zolieapi.dto.response.StoryResponse;
import com.example.zolieapi.dto.response.StoryPreviewResponse;
import com.example.zolieapi.dto.response.StoryRingResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.exception.ErrorCode;
import com.example.zolieapi.mapper.MessageMapper;
import com.example.zolieapi.mapper.StoryMapper;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.MediaAsset;
import com.example.zolieapi.model.Message;
import com.example.zolieapi.model.Post;
import com.example.zolieapi.model.Reel;
import com.example.zolieapi.model.Story;
import com.example.zolieapi.model.StorySticker;
import com.example.zolieapi.model.StoryStickerResponse;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.MediaKind;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.MessageType;
import com.example.zolieapi.model.enums.NotificationTarget;
import com.example.zolieapi.model.enums.NotificationType;
import com.example.zolieapi.model.enums.ReelStatus;
import com.example.zolieapi.model.enums.StickerType;
import com.example.zolieapi.model.enums.StoryAudience;
import com.example.zolieapi.repository.MessageRepository;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.repository.StoryRepository;
import com.example.zolieapi.repository.StoryRepository.ReactionRow;
import com.example.zolieapi.repository.StoryRepository.RingRow;
import com.example.zolieapi.repository.StoryStickerRepository;
import com.example.zolieapi.repository.StoryStickerRepository.OptionRow;
import com.example.zolieapi.repository.StoryStickerResponseRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.security.Viewer;
import com.example.zolieapi.service.ConversationService;
import com.example.zolieapi.service.IdempotencyService;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.NotificationService;
import com.example.zolieapi.service.StoryService;
import com.example.zolieapi.service.VisibilityService;
import com.example.zolieapi.service.event.StoryFeedEvent;
import com.example.zolieapi.service.event.StoryReactionEvent;
import com.example.zolieapi.service.event.StoryStickerVotedEvent;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StoryServiceImpl implements StoryService {

    private static final String RESOURCE = "story";
    private static final Duration LIFETIME = Duration.ofHours(24);
    private static final int MAX_PROMPT = 100;
    private static final int MAX_EMOJI = 16;
    private static final int MAX_ANSWER = 300;
    private static final int MAX_REPLY = 2000;
    private static final int MAX_TEXT = 500;
    private static final int MAX_OPTION = 40;
    private static final int MIN_OPTIONS = 2;
    private static final int MAX_OPTIONS = 4;
    private static final int MAX_URL = 500;
    private static final int MAX_MENTIONS = 5;
    private static final Set<StickerType> CHOICE_TYPES = EnumSet.of(StickerType.POLL, StickerType.QUIZ);

    private final StoryRepository storyRepository;
    private final StoryStickerRepository stickerRepository;
    private final StoryStickerResponseRepository responseRepository;
    private final UserRepository userRepository;
    private final PostRepository postRepository;
    private final ReelRepository reelRepository;
    private final MessageRepository messageRepository;
    private final MediaService mediaService;
    private final ConversationService conversationService;
    private final NotificationService notificationService;
    private final VisibilityService visibilityService;
    private final IdempotencyService idempotencyService;
    private final RateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final StoryMapper storyMapper;
    private final UserMapper userMapper;
    private final MessageMapper messageMapper;

    @Override
    @Transactional
    public StoryResponse create(UUID userId, UUID idempotencyKey, CreateStoryRequest request) {
        Optional<UUID> existing = idempotencyService.find(userId, idempotencyKey, RESOURCE);
        if (existing.isPresent()) {
            return toResponse(userId, requireOwn(userId, existing.get()));
        }
        String text = Texts.clean(request.text(), MAX_TEXT, "text");
        requireSingleContent(request, text);
        if (request.mediaId() != null) {
            MediaAsset media = mediaService.requireUsable(userId, request.mediaId(), MediaPurpose.STORY);
            if (media.getKind() == MediaKind.AUDIO) {
                throw ApiException.rule("A story needs a photo or a video.");
            }
        }
        if (request.sharedPostId() != null) {
            requireShareablePost(userId, request.sharedPostId());
        }
        if (request.sharedReelId() != null) {
            requireShareableReel(userId, request.sharedReelId());
        }
        List<StickerRequest> stickers = request.stickers() == null ? List.of() : request.stickers();
        validateStickers(stickers);
        List<UUID> mentioned = requireMentionable(userId, stickers);

        rateLimiter.check("story", userId, 30, Duration.ofHours(1));
        Instant now = Instant.now();
        Story story = storyRepository.saveAndFlush(Story.builder()
                .authorId(userId)
                .mediaId(request.mediaId())
                .textContent(text)
                .textBackground(Texts.clean(request.textBackground()))
                .sharedPostId(request.sharedPostId())
                .sharedReelId(request.sharedReelId())
                .audience(request.audience() == null
                        ? StoryAudience.EVERYONE
                        : Enums.parse(StoryAudience.class, request.audience(), "audience"))
                .createdAt(now)
                .expiresAt(now.plus(LIFETIME))
                .build());
        stickers.forEach(sticker -> saveSticker(story.getId(), sticker));
        idempotencyService.remember(userId, idempotencyKey, RESOURCE, story.getId());
        for (UUID mentionedId : mentioned) {
            if (storyRepository.findVisible(story.getId(), mentionedId).isPresent()) {
                notificationService.send(mentionedId, userId, NotificationType.MENTION, NotificationTarget.STORY,
                        story.getId());
            }
        }
        eventPublisher.publishEvent(new StoryFeedEvent(StoryFeedEvent.NEW_STORY, story));
        return toResponse(userId, story);
    }

    @Override
    @Transactional
    public void delete(UUID userId, UUID storyId) {
        Story story = requireOwn(userId, storyId);
        storyRepository.deleteQuietly(storyId);
        mediaService.deleteAll(Arrays.asList(story.getMediaId()));
        eventPublisher.publishEvent(new StoryFeedEvent(StoryFeedEvent.STORY_REMOVED, story));
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoryRingResponse> feed(UUID userId) {
        List<RingRow> rings = storyRepository.findRings(userId);
        List<UUID> authorIds = rings.stream().map(RingRow::getUserId).toList();
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(authorIds);
        Map<UUID, StoryPreviewResponse> previews = storyMapper.previews(userId, authorIds);
        return rings.stream()
                .map(ring -> new StoryRingResponse(users.get(ring.getUserId()), Boolean.TRUE.equals(ring.getHasUnseen()),
                        Boolean.TRUE.equals(ring.getCloseFriends()), ring.getStoryCount(),
                        previews.get(ring.getUserId())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoryResponse> listByAuthor(UUID viewerId, UUID authorId) {
        visibilityService.requireCanSeeContentOf(viewerId, authorId);
        return storyMapper.toResponses(viewerId, storyRepository.findActiveByAuthor(authorId, viewerId));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<StoryResponse> listArchive(UUID userId, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return CursorPage.of(storyRepository.findArchive(userId, from.time(), from.id(), size + 1), size,
                story -> new Cursor(story.getCreatedAt(), story.getId()), page -> storyMapper.toResponses(userId, page));
    }

    @Override
    @Transactional(readOnly = true)
    public StoryResponse get(UUID viewerId, UUID storyId) {
        Story story = storyRepository.findInteractable(storyId, viewerId)
                .or(() -> storyRepository.findOwn(storyId, viewerId))
                .orElseThrow(ApiException::notFound);
        return toResponse(viewerId, story);
    }

    @Override
    @Transactional
    public void markSeen(UUID viewerId, UUID storyId) {
        Story story = requireVisible(viewerId, storyId);
        if (!story.getAuthorId().equals(viewerId) && storyRepository.insertView(storyId, viewerId) == 1) {
            storyRepository.addView(storyId);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<UserSummaryResponse> listViewers(UUID userId, UUID storyId, String cursor, Integer limit) {
        requireOwn(userId, storyId);
        int size = CursorPage.limit(limit);
        return CursorPage.of(userRepository.findStoryViewers(storyId, Cursor.decode(cursor).id(), size + 1), size,
                user -> Cursor.ofId(user.getId()), userMapper::toSummaries);
    }

    @Override
    @Transactional
    public MessageResponse reply(UUID userId, UUID storyId, String text) {
        rateLimiter.check("message", userId, 30, Duration.ofMinutes(1));
        Story story = requireInteractableByOthers(userId, storyId);
        requireAcceptsReplies(story.getAuthorId(), userId);
        Message message = conversationService.deliverDirect(userId, story.getAuthorId(), MessageType.STORY_REPLY,
                Texts.required(text, MAX_REPLY, "text"), storyId);
        notificationService.send(story.getAuthorId(), userId, NotificationType.STORY_REPLY, NotificationTarget.STORY, storyId);
        return messageMapper.toResponse(message);
    }

    @Override
    @Transactional
    public MessageResponse react(UUID userId, UUID storyId, String reaction) {
        rateLimiter.check("story-reaction", userId, 60, Duration.ofMinutes(1));
        String emoji = Reactions.require(reaction);
        Story story = requireInteractableByOthers(userId, storyId);
        requireAcceptsReplies(story.getAuthorId(), userId);
        storyRepository.lock("story-reaction:" + storyId + ":" + userId);
        Optional<ReactionRow> existing = storyRepository.findReaction(storyId, userId);
        if (existing.isPresent() && emoji.equals(existing.get().getReaction()) && existing.get().getMessageId() != null) {
            Optional<Message> current = messageRepository.findById(existing.get().getMessageId())
                    .filter(message -> message.getDeletedAt() == null && message.getUnsentAt() == null);
            if (current.isPresent()) {
                return messageMapper.toResponse(current.get());
            }
        }
        UUID replaced = existing.map(ReactionRow::getMessageId).orElse(null);
        if (replaced != null) {
            conversationService.withdraw(userId, replaced);
        }
        Message message = conversationService.deliverStoryReaction(userId, story.getAuthorId(), storyId, emoji);
        storyRepository.upsertReaction(storyId, userId, emoji, message.getId());
        notificationService.send(story.getAuthorId(), userId, NotificationType.STORY_REPLY, NotificationTarget.STORY, storyId);
        eventPublisher.publishEvent(new StoryReactionEvent(storyId, story.getAuthorId(), userId, emoji, message.getId(),
                replaced));
        return messageMapper.toResponse(message);
    }

    @Override
    @Transactional
    public void removeReaction(UUID userId, UUID storyId) {
        Optional<Story> story = storyRepository.findById(storyId);
        Optional<ReactionRow> existing = storyRepository.findReaction(storyId, userId);
        if (story.isEmpty() || existing.isEmpty()) {
            return;
        }
        storyRepository.deleteReaction(storyId, userId);
        UUID messageId = existing.get().getMessageId();
        if (messageId != null) {
            conversationService.withdraw(userId, messageId);
        }
        eventPublisher.publishEvent(new StoryReactionEvent(storyId, story.get().getAuthorId(), userId, null, null,
                messageId));
    }

    @Override
    @Transactional
    public MessageResponse answerSticker(UUID userId, UUID storyId, UUID stickerId, StickerAnswerRequest request) {
        rateLimiter.check("message", userId, 30, Duration.ofMinutes(1));
        Story story = requireVisibleToOthers(userId, storyId);
        requireAcceptsReplies(story.getAuthorId(), userId);
        StorySticker sticker = requireSticker(storyId, stickerId);
        if (responseRepository.findByStickerIdAndResponderId(stickerId, userId).isPresent()) {
            throw new ApiException(ErrorCode.ALREADY_ANSWERED);
        }
        StoryStickerResponse response = StoryStickerResponse.builder().stickerId(stickerId).responderId(userId).build();
        String messageText = switch (sticker.getType()) {
            case QUESTION -> {
                response.setAnswerText(Texts.required(request.text(), MAX_ANSWER, "text"));
                yield response.getAnswerText();
            }
            case EMOJI_SLIDER -> {
                if (request.value() == null || request.value() < 0 || request.value() > 100) {
                    throw ApiException.rule("value must be between 0 and 100.");
                }
                response.setSliderValue(request.value());
                yield sticker.getEmoji() + " " + request.value() + "%";
            }
            case COUNTDOWN -> throw ApiException.rule("A countdown sticker has no answer. Use the reminder instead.");
            case POLL, QUIZ -> throw ApiException.rule("Vote with POST /stories/{id}/stickers/{stickerId}/votes.");
            case LINK, MENTION -> throw ApiException.rule("This sticker has no answer.");
        };
        Message message = conversationService.deliverDirect(userId, story.getAuthorId(), MessageType.STORY_REPLY,
                messageText, storyId);
        response.setMessageId(message.getId());
        responseRepository.save(response);
        stickerRepository.addResponse(stickerId);
        notificationService.send(story.getAuthorId(), userId, NotificationType.STICKER_RESPONSE,
                NotificationTarget.STORY_STICKER, stickerId);
        return messageMapper.toResponse(message);
    }

    @Override
    @Transactional
    public StickerResponse vote(UUID userId, UUID storyId, UUID stickerId, int option) {
        rateLimiter.check("sticker-vote", userId, 60, Duration.ofMinutes(1));
        Story story = requireVisibleToOthers(userId, storyId);
        StorySticker sticker = requireSticker(storyId, stickerId);
        if (!CHOICE_TYPES.contains(sticker.getType())) {
            throw ApiException.rule("Only poll and quiz stickers take votes.");
        }
        List<OptionRow> options = stickerRepository.findOptions(List.of(stickerId));
        if (option < 0 || option >= options.size()) {
            throw ApiException.rule("option must be one of the sticker's choices.");
        }
        storyRepository.lock("sticker-vote:" + stickerId + ":" + userId);
        if (responseRepository.findByStickerIdAndResponderId(stickerId, userId).isPresent()) {
            throw new ApiException(ErrorCode.ALREADY_ANSWERED);
        }
        StoryStickerResponse response = responseRepository.saveAndFlush(StoryStickerResponse.builder()
                .stickerId(stickerId)
                .responderId(userId)
                .optionIndex(option)
                .build());
        stickerRepository.addOptionVote(stickerId, option);
        stickerRepository.addResponse(stickerId);
        eventPublisher.publishEvent(new StoryStickerVotedEvent(storyId, stickerId, story.getAuthorId(), userId, option));
        return storyMapper.toSticker(sticker, response, false, stickerRepository.findOptions(List.of(stickerId)), null);
    }

    @Override
    @Transactional(readOnly = true)
    public StickerAnswersResponse listStickerAnswers(UUID userId, UUID storyId, UUID stickerId, String cursor,
                                                     Integer limit) {
        requireOwn(userId, storyId);
        StorySticker sticker = requireSticker(storyId, stickerId);
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        CursorPage<StickerAnswerResponse> page = CursorPage.of(
                responseRepository.findAnswers(stickerId, from.time(), from.id(), size + 1), size,
                response -> new Cursor(response.getCreatedAt(), response.getId()), this::toAnswers);
        return new StickerAnswersResponse(page.items(), page.nextCursor(), sticker.getResponseCount(),
                responseRepository.averageSlider(stickerId));
    }

    @Override
    @Transactional
    public void setReminder(UUID userId, UUID storyId, UUID stickerId, boolean remind) {
        requireVisible(userId, storyId);
        StorySticker sticker = requireSticker(storyId, stickerId);
        if (sticker.getType() != StickerType.COUNTDOWN) {
            throw ApiException.rule("Only countdown stickers have reminders.");
        }
        Optional<StoryStickerResponse> existing = responseRepository.findByStickerIdAndResponderId(stickerId, userId);
        if (remind && existing.isEmpty()) {
            responseRepository.save(StoryStickerResponse.builder()
                    .stickerId(stickerId)
                    .responderId(userId)
                    .remindMe(true)
                    .build());
        }
        if (!remind && existing.isPresent()) {
            responseRepository.delete(existing.get());
        }
    }

    private void requireAcceptsReplies(UUID authorId, UUID userId) {
        User author = visibilityService.requireActiveUser(authorId);
        if (!visibilityService.allows(author.getStoryRepliesFrom(), authorId, userId)) {
            throw new ApiException(ErrorCode.FORBIDDEN, "This person does not accept replies from you.");
        }
    }

    private void requireSingleContent(CreateStoryRequest request, String text) {
        long parts = Stream.of(request.mediaId(), text, request.sharedPostId(), request.sharedReelId())
                .filter(Objects::nonNull)
                .count();
        if (parts != 1) {
            throw ApiException.rule("A moment needs exactly one of: mediaId, text, sharedPostId or sharedReelId.");
        }
    }

    private void requireShareablePost(UUID userId, UUID postId) {
        Post post = postRepository.findVisible(postId, userId).orElseThrow(() -> ApiException.rule("The post was not found."));
        boolean publicPost = postRepository.findVisible(postId, Viewer.GUEST).isPresent();
        if (!post.getAuthorId().equals(userId) && !publicPost) {
            throw ApiException.rule("Only public posts can be shared as a moment.");
        }
    }

    private void requireShareableReel(UUID userId, UUID reelId) {
        Reel reel = reelRepository.findVisible(reelId, userId)
                .filter(found -> found.getStatus() == ReelStatus.READY)
                .orElseThrow(() -> ApiException.rule("The Reel was not found."));
        boolean publicReel = reelRepository.findVisible(reelId, Viewer.GUEST).isPresent();
        if (!reel.getAuthorId().equals(userId) && !publicReel) {
            throw ApiException.rule("Only public Reels can be shared as a moment.");
        }
    }

    private void validateStickers(List<StickerRequest> stickers) {
        Set<StickerType> seen = EnumSet.noneOf(StickerType.class);
        int mentions = 0;
        for (StickerRequest sticker : stickers) {
            StickerType type = Enums.require(StickerType.class, sticker.type(), "sticker type");
            if (type == StickerType.MENTION) {
                mentions++;
            } else if (!seen.add(type)) {
                throw ApiException.rule("A story can have at most one sticker of each type.");
            }
            switch (type) {
                case QUESTION -> Texts.required(sticker.prompt(), MAX_PROMPT, "sticker prompt");
                case EMOJI_SLIDER -> Texts.required(sticker.emoji(), MAX_EMOJI, "sticker emoji");
                case COUNTDOWN -> {
                    Texts.required(sticker.prompt(), MAX_PROMPT, "sticker prompt");
                    Instant now = Instant.now();
                    boolean withinStory = sticker.endsAt() != null && sticker.endsAt().isAfter(now)
                            && !sticker.endsAt().isAfter(now.plus(LIFETIME));
                    if (!withinStory) {
                        throw ApiException.rule("The countdown must end within the next 24 hours.");
                    }
                }
                case POLL -> {
                    Texts.clean(sticker.prompt(), MAX_PROMPT, "sticker prompt");
                    cleanOptions(sticker.options());
                }
                case QUIZ -> {
                    Texts.required(sticker.prompt(), MAX_PROMPT, "sticker prompt");
                    int count = cleanOptions(sticker.options()).size();
                    if (sticker.correctOption() == null || sticker.correctOption() < 0 || sticker.correctOption() >= count) {
                        throw ApiException.rule("correctOption must point to one of the quiz choices.");
                    }
                }
                case LINK -> {
                    Texts.clean(sticker.prompt(), MAX_PROMPT, "sticker prompt");
                    requireLink(sticker.url());
                }
                case MENTION -> {
                    if (sticker.userId() == null) {
                        throw ApiException.invalid("userId is required for a mention sticker");
                    }
                }
            }
            if (isOutsideUnit(sticker.x()) || isOutsideUnit(sticker.y())) {
                throw ApiException.rule("Sticker x and y must be between 0 and 1.");
            }
        }
        if (mentions > MAX_MENTIONS) {
            throw ApiException.rule("A story can mention at most " + MAX_MENTIONS + " people.");
        }
    }

    private List<UUID> requireMentionable(UUID userId, List<StickerRequest> stickers) {
        List<UUID> mentioned = stickers.stream()
                .filter(sticker -> Enums.require(StickerType.class, sticker.type(), "sticker type") == StickerType.MENTION)
                .map(StickerRequest::userId)
                .toList();
        if (new HashSet<>(mentioned).size() != mentioned.size()) {
            throw ApiException.rule("Mention each person only once.");
        }
        for (UUID mentionedId : mentioned) {
            User user = visibilityService.requireReachableUser(userId, mentionedId);
            if (!mentionedId.equals(userId) && !visibilityService.allows(user.getWhoCanMention(), mentionedId, userId)) {
                throw new ApiException(ErrorCode.FORBIDDEN, "This person does not allow mentions from you.");
            }
        }
        return mentioned;
    }

    private List<String> cleanOptions(List<String> options) {
        List<String> cleaned = options == null ? List.of() : options.stream().map(Texts::clean).toList();
        boolean invalidCount = cleaned.size() < MIN_OPTIONS || cleaned.size() > MAX_OPTIONS;
        if (invalidCount || cleaned.contains(null) || cleaned.stream().distinct().count() != cleaned.size()) {
            throw ApiException.rule("A poll or quiz needs 2 to 4 different choices.");
        }
        cleaned.forEach(option -> Texts.clean(option, MAX_OPTION, "choice"));
        return cleaned;
    }

    private String requireLink(String url) {
        String cleaned = Texts.required(url, MAX_URL, "url");
        try {
            URI uri = new URI(cleaned);
            String scheme = uri.getScheme();
            boolean web = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
            if (!web || uri.getHost() == null || uri.getHost().isBlank() || uri.getRawUserInfo() != null) {
                throw ApiException.rule("url must be an http or https address.");
            }
            return cleaned;
        } catch (URISyntaxException e) {
            throw ApiException.rule("url must be an http or https address.");
        }
    }

    private boolean isOutsideUnit(Float value) {
        return value != null && (value < 0 || value > 1);
    }

    private void saveSticker(UUID storyId, StickerRequest request) {
        StickerType type = Enums.require(StickerType.class, request.type(), "sticker type");
        StorySticker sticker = StorySticker.builder()
                .storyId(storyId)
                .type(type)
                .prompt(Texts.clean(request.prompt(), MAX_PROMPT, "sticker prompt"))
                .emoji(Texts.clean(request.emoji(), MAX_EMOJI, "sticker emoji"))
                .countdownEndsAt(type == StickerType.COUNTDOWN ? request.endsAt() : null)
                .correctOption(type == StickerType.QUIZ ? request.correctOption() : null)
                .linkUrl(type == StickerType.LINK ? requireLink(request.url()) : null)
                .mentionedUserId(type == StickerType.MENTION ? request.userId() : null)
                .build();
        if (request.x() != null) {
            sticker.setPosX(request.x());
        }
        if (request.y() != null) {
            sticker.setPosY(request.y());
        }
        if (request.scale() != null) {
            sticker.setScale(request.scale());
        }
        if (request.rotation() != null) {
            sticker.setRotationDeg(request.rotation());
        }
        StorySticker saved = stickerRepository.saveAndFlush(sticker);
        if (CHOICE_TYPES.contains(type)) {
            List<String> options = cleanOptions(request.options());
            for (int position = 0; position < options.size(); position++) {
                stickerRepository.insertOption(saved.getId(), position, options.get(position));
            }
        }
    }

    private StoryResponse toResponse(UUID viewerId, Story story) {
        return storyMapper.toResponses(viewerId, List.of(story)).stream()
                .findFirst()
                .orElseThrow(ApiException::notFound);
    }

    private Story requireVisible(UUID viewerId, UUID storyId) {
        return storyRepository.findVisible(storyId, viewerId).orElseThrow(ApiException::notFound);
    }

    private Story requireVisibleToOthers(UUID viewerId, UUID storyId) {
        Story story = requireVisible(viewerId, storyId);
        if (story.getAuthorId().equals(viewerId)) {
            throw ApiException.rule("You cannot reply to your own story.");
        }
        return story;
    }

    private Story requireInteractableByOthers(UUID viewerId, UUID storyId) {
        Story story = storyRepository.findInteractable(storyId, viewerId).orElseThrow(ApiException::notFound);
        if (story.getAuthorId().equals(viewerId)) {
            throw ApiException.rule("You cannot reply to your own story.");
        }
        return story;
    }

    private Story requireOwn(UUID userId, UUID storyId) {
        Optional<Story> own = storyRepository.findOwn(storyId, userId);
        if (own.isPresent()) {
            return own.get();
        }
        if (storyRepository.findVisible(storyId, userId).isPresent()) {
            throw ApiException.forbidden();
        }
        throw ApiException.notFound();
    }

    private StorySticker requireSticker(UUID storyId, UUID stickerId) {
        return stickerRepository.findById(stickerId)
                .filter(sticker -> sticker.getStoryId().equals(storyId))
                .orElseThrow(ApiException::notFound);
    }

    private List<StickerAnswerResponse> toAnswers(List<StoryStickerResponse> responses) {
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(
                responses.stream().map(StoryStickerResponse::getResponderId).toList());
        return responses.stream()
                .map(response -> new StickerAnswerResponse(users.get(response.getResponderId()),
                        response.getAnswerText(), response.getSliderValue(), response.getCreatedAt(),
                        response.getOptionIndex()))
                .toList();
    }
}
