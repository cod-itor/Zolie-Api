package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.HighlightRequest;
import com.example.zolieapi.dto.response.HighlightDetailResponse;
import com.example.zolieapi.dto.response.HighlightResponse;
import com.example.zolieapi.dto.response.MediaItemResponse;
import com.example.zolieapi.dto.response.StoryResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.StoryMapper;
import com.example.zolieapi.mapper.UserMapper;
import com.example.zolieapi.model.Highlight;
import com.example.zolieapi.model.MediaAsset;
import com.example.zolieapi.model.Story;
import com.example.zolieapi.model.enums.MediaKind;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.repository.HighlightRepository;
import com.example.zolieapi.repository.HighlightRepository.StatsRow;
import com.example.zolieapi.repository.StoryRepository;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.HighlightService;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.VisibilityService;
import com.example.zolieapi.service.event.HighlightChangedEvent;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class HighlightServiceImpl implements HighlightService {

    private static final int MAX_TITLE = 40;
    private static final int MAX_HIGHLIGHTS = 100;
    private static final int MAX_STORIES = 100;

    private final HighlightRepository highlightRepository;
    private final StoryRepository storyRepository;
    private final MediaService mediaService;
    private final VisibilityService visibilityService;
    private final RateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final StoryMapper storyMapper;
    private final UserMapper userMapper;

    @Override
    @Transactional
    public HighlightResponse create(UUID userId, HighlightRequest request) {
        rateLimiter.check("highlight", userId, 30, Duration.ofHours(1));
        String title = Texts.required(request.title(), MAX_TITLE, "title");
        if (highlightRepository.countByOwnerId(userId) >= MAX_HIGHLIGHTS) {
            throw ApiException.rule("You can have up to " + MAX_HIGHLIGHTS + " highlights.");
        }
        List<UUID> storyIds = request.storyIds() == null ? List.of() : request.storyIds().stream().distinct().toList();
        storyIds.forEach(storyId -> requireOwnStory(userId, storyId));
        Highlight highlight = Highlight.builder().ownerId(userId).title(title).build();
        applyCover(userId, highlight, request);
        Highlight saved = highlightRepository.saveAndFlush(highlight);
        storyIds.forEach(storyId -> highlightRepository.insertStory(saved.getId(), storyId));
        eventPublisher.publishEvent(new HighlightChangedEvent(userId, saved.getId(), HighlightChangedEvent.CREATED));
        return toResponses(userId, List.of(saved)).get(0);
    }

    @Override
    @Transactional
    public HighlightResponse update(UUID userId, UUID highlightId, HighlightRequest request) {
        Highlight highlight = requireOwn(userId, highlightId);
        if (request.title() != null) {
            highlight.setTitle(Texts.required(request.title(), MAX_TITLE, "title"));
        }
        applyCover(userId, highlight, request);
        Highlight saved = highlightRepository.saveAndFlush(highlight);
        eventPublisher.publishEvent(new HighlightChangedEvent(userId, highlightId, HighlightChangedEvent.UPDATED));
        return toResponses(userId, List.of(saved)).get(0);
    }

    @Override
    @Transactional
    public void delete(UUID userId, UUID highlightId) {
        Highlight highlight = requireOwn(userId, highlightId);
        UUID cover = highlight.getCoverMediaId();
        highlightRepository.delete(highlight);
        highlightRepository.flush();
        mediaService.deleteAll(Stream.of(cover).filter(Objects::nonNull).toList());
        eventPublisher.publishEvent(new HighlightChangedEvent(userId, highlightId, HighlightChangedEvent.DELETED));
    }

    @Override
    @Transactional
    public void addStory(UUID userId, UUID highlightId, UUID storyId) {
        requireOwn(userId, highlightId);
        requireOwnStory(userId, storyId);
        if (highlightRepository.countStories(highlightId) >= MAX_STORIES) {
            throw ApiException.rule("A highlight can have up to " + MAX_STORIES + " stories.");
        }
        if (highlightRepository.insertStory(highlightId, storyId) == 1) {
            highlightRepository.touch(highlightId);
            eventPublisher.publishEvent(new HighlightChangedEvent(userId, highlightId, HighlightChangedEvent.UPDATED));
        }
    }

    @Override
    @Transactional
    public void removeStory(UUID userId, UUID highlightId, UUID storyId) {
        requireOwn(userId, highlightId);
        if (highlightRepository.deleteStory(highlightId, storyId) == 1) {
            highlightRepository.touch(highlightId);
            eventPublisher.publishEvent(new HighlightChangedEvent(userId, highlightId, HighlightChangedEvent.UPDATED));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<HighlightResponse> listByUser(UUID viewerId, UUID ownerId) {
        visibilityService.requireCanSeeContentOf(viewerId, ownerId);
        return toResponses(viewerId, highlightRepository.findByOwnerIdOrderByUpdatedAtDescIdDesc(ownerId));
    }

    @Override
    @Transactional(readOnly = true)
    public HighlightDetailResponse get(UUID viewerId, UUID highlightId) {
        Highlight highlight = highlightRepository.findById(highlightId).orElseThrow(ApiException::notFound);
        visibilityService.requireCanSeeContentOf(viewerId, highlight.getOwnerId());
        List<Story> stories = storyRepository.findInHighlight(highlightId, viewerId);
        boolean mine = highlight.getOwnerId().equals(viewerId);
        if (stories.isEmpty() && !mine) {
            throw ApiException.notFound();
        }
        List<StoryResponse> storyResponses = storyMapper.toResponses(viewerId, stories);
        HighlightResponse summary = toResponses(viewerId, List.of(highlight)).get(0);
        return new HighlightDetailResponse(highlight.getId(), highlight.getTitle(),
                userMapper.summariesById(List.of(highlight.getOwnerId())).get(highlight.getOwnerId()),
                summary.cover(), storyResponses, highlight.getCreatedAt(), highlight.getUpdatedAt());
    }

    private void applyCover(UUID userId, Highlight highlight, HighlightRequest request) {
        UUID previous = highlight.getCoverMediaId();
        if (request.coverMediaId() != null && !request.coverMediaId().equals(previous)) {
            MediaAsset media = mediaService.requireUsable(userId, request.coverMediaId(), MediaPurpose.STORY);
            if (media.getKind() != MediaKind.IMAGE) {
                throw ApiException.rule("A highlight cover must be a photo.");
            }
            highlight.setCoverMediaId(media.getId());
            highlight.setCoverStoryId(null);
        } else if (request.coverMediaId() == null && request.coverStoryId() != null) {
            requireOwnStory(userId, request.coverStoryId());
            highlight.setCoverStoryId(request.coverStoryId());
            highlight.setCoverMediaId(null);
        }
        if (previous != null && !previous.equals(highlight.getCoverMediaId()) && highlight.getId() != null) {
            highlightRepository.saveAndFlush(highlight);
            mediaService.deleteAll(List.of(previous));
        }
    }

    private void requireOwnStory(UUID userId, UUID storyId) {
        if (storyRepository.findOwn(storyId, userId).isEmpty()) {
            throw ApiException.rule("Story " + storyId + " was not found among your stories.");
        }
    }

    private Highlight requireOwn(UUID userId, UUID highlightId) {
        Highlight highlight = highlightRepository.findById(highlightId).orElseThrow(ApiException::notFound);
        if (!highlight.getOwnerId().equals(userId)) {
            throw ApiException.forbidden();
        }
        return highlight;
    }

    private List<HighlightResponse> toResponses(UUID viewerId, List<Highlight> highlights) {
        if (highlights.isEmpty()) {
            return List.of();
        }
        Map<UUID, StatsRow> stats = highlightRepository
                .findStats(highlights.stream().map(Highlight::getId).toList(), viewerId).stream()
                .collect(Collectors.toMap(StatsRow::getHighlightId, Function.identity()));
        Map<UUID, MediaItemResponse> media = mediaService.items(Stream.concat(
                highlights.stream().map(Highlight::getCoverMediaId),
                stats.values().stream().flatMap(row -> Stream.of(row.getCoverStoryMediaId(), row.getFirstMediaId())))
                .filter(Objects::nonNull)
                .toList());
        return highlights.stream()
                .filter(highlight -> highlight.getOwnerId().equals(viewerId) || stats.containsKey(highlight.getId()))
                .map(highlight -> {
                    StatsRow row = stats.get(highlight.getId());
                    MediaItemResponse cover = Stream.of(highlight.getCoverMediaId(),
                                    row == null ? null : row.getCoverStoryMediaId(),
                                    row == null ? null : row.getFirstMediaId())
                            .filter(Objects::nonNull)
                            .map(media::get)
                            .filter(Objects::nonNull)
                            .findFirst()
                            .orElse(null);
                    return new HighlightResponse(highlight.getId(), highlight.getTitle(), cover,
                            row == null ? 0 : row.getTotal(), highlight.getCreatedAt(), highlight.getUpdatedAt());
                })
                .toList();
    }
}
