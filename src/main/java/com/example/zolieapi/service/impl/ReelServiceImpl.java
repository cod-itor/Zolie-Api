package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.Enums;
import com.example.zolieapi.common.RankCursor;
import com.example.zolieapi.common.RankedItem;
import com.example.zolieapi.common.RankedPages;
import com.example.zolieapi.common.Reactions;
import com.example.zolieapi.common.Texts;
import com.example.zolieapi.dto.request.CreateReelRequest;
import com.example.zolieapi.dto.request.ReelViewRequest;
import com.example.zolieapi.dto.response.LikeResponse;
import com.example.zolieapi.dto.response.ReelResponse;
import com.example.zolieapi.dto.response.SaveResponse;
import com.example.zolieapi.dto.response.ShareResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.ReelMapper;
import com.example.zolieapi.model.MediaAsset;
import com.example.zolieapi.model.Reel;
import com.example.zolieapi.model.enums.MediaPurpose;
import com.example.zolieapi.model.enums.NotificationTarget;
import com.example.zolieapi.model.enums.NotificationType;
import com.example.zolieapi.model.enums.ReelStatus;
import com.example.zolieapi.model.enums.Visibility;
import com.example.zolieapi.repository.DiscoveryRepository;
import com.example.zolieapi.repository.PostRepository.ReactionRow;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.security.RateLimiter;
import com.example.zolieapi.service.FeedService;
import com.example.zolieapi.service.HashtagService;
import com.example.zolieapi.service.IdempotencyService;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.MentionService;
import com.example.zolieapi.service.NotificationService;
import com.example.zolieapi.service.PlaceService;
import com.example.zolieapi.service.ReelService;
import com.example.zolieapi.service.SoundService;
import com.example.zolieapi.service.VisibilityService;
import com.example.zolieapi.service.event.ContentStatsEvent;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ReelServiceImpl implements ReelService {

    private static final String RESOURCE = "reel";
    private static final String FOLLOWING_TAB = "following";
    private static final int MAX_CAPTION = 2200;
    private static final int MIN_REEL_MS = 1_000;
    private static final int MAX_REEL_MS = 90_000;
    private static final int MAX_VIEWS_PER_BATCH = 50;
    private static final long MIN_WATCHED_MS = 1000;
    private static final long MAX_WATCHED_MS = 3_600_000;
    private static final double COMPLETED_SHARE = 0.9;
    private static final int INTEREST_CANDIDATES = 150;
    private static final int COLD_START_INTEREST_CANDIDATES = 300;

    private final ReelRepository reelRepository;
    private final MediaService mediaService;
    private final MentionService mentionService;
    private final HashtagService hashtagService;
    private final SoundService soundService;
    private final PlaceService placeService;
    private final NotificationService notificationService;
    private final VisibilityService visibilityService;
    private final IdempotencyService idempotencyService;
    private final RateLimiter rateLimiter;
    private final ReelMapper reelMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final DiscoveryRepository discoveryRepository;
    private final FeedService feedService;

    @Override
    @Transactional
    public ReelResponse create(UUID userId, UUID idempotencyKey, CreateReelRequest request) {
        Optional<UUID> existing = idempotencyService.find(userId, idempotencyKey, RESOURCE);
        if (existing.isPresent()) {
            return get(userId, existing.get());
        }
        MediaAsset video = mediaService.requireUsable(userId, request.videoMediaId(), MediaPurpose.REEL);
        int lengthMs = keptLength(video.getDurationMs(), request);
        String caption = Texts.clean(request.caption(), MAX_CAPTION, "caption");
        rateLimiter.check("reel", userId, 20, Duration.ofHours(1));
        Reel reel = reelRepository.save(Reel.builder()
                .authorId(userId)
                .videoId(video.getId())
                .caption(caption)
                .durationMs(lengthMs)
                .placeId(requirePlace(request.placeId()))
                .soundId(request.soundId() == null
                        ? soundService.createOriginal(userId, lengthMs)
                        : soundService.use(request.soundId()))
                .commentsEnabled(!Boolean.FALSE.equals(request.commentsEnabled()))
                .visibility(request.visibility() == null
                        ? Visibility.PUBLIC
                        : Enums.parse(Visibility.class, request.visibility(), "visibility"))
                .trimStartMs(request.trimStartMs())
                .trimEndMs(request.trimEndMs())
                .coverTimeMs(request.coverTimeMs())
                .build());
        hashtagService.tagReel(reel.getId(), caption);
        mentionService.mention(userId, caption, request.taggedUserIds(), NotificationTarget.REEL, reel.getId());
        idempotencyService.remember(userId, idempotencyKey, RESOURCE, reel.getId());
        return reelMapper.toResponse(userId, reel);
    }

    @Override
    @Transactional(readOnly = true)
    public ReelResponse get(UUID viewerId, UUID reelId) {
        return reelMapper.toResponse(viewerId, requireVisible(viewerId, reelId));
    }

    @Override
    @Transactional
    public void delete(UUID userId, UUID reelId) {
        Reel reel = requireVisible(userId, reelId);
        if (!reel.getAuthorId().equals(userId)) {
            throw ApiException.forbidden();
        }
        reelRepository.deleteQuietly(reelId);
        mediaService.deleteAll(Arrays.asList(reel.getVideoId(), reel.getThumbnailId()));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ReelResponse> feed(UUID viewerId, String tab, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        if (FOLLOWING_TAB.equalsIgnoreCase(tab)) {
            Cursor from = Cursor.decode(cursor);
            return page(viewerId, reelRepository.findFollowingFeed(viewerId, from.time(), from.id(), size + 1), size);
        }
        RankCursor from = RankCursor.decode(cursor, discoveryRepository::currentTime);
        if (!from.isRanked()) {
            return page(viewerId, reelRepository.findFeed(viewerId, from.after().time(), from.after().id(), size + 1),
                    size);
        }
        int interestLimit = feedService.isColdStart(viewerId) ? COLD_START_INTEREST_CANDIDATES : INTEREST_CANDIDATES;
        List<RankedItem> ranked = RankedPages.spreadAuthors(
                discoveryRepository.rankReelsForYou(viewerId, from.anchor(), interestLimit).stream()
                        .map(row -> new RankedItem(row.getId(), row.getAuthorId(),
                                RankedPages.position(row.getCreatedMicros(), row.getId())))
                        .toList());
        return RankedPages.page(from, size, ranked, Reel::getId, reelRepository::findAllById,
                reel -> new Cursor(reel.getCreatedAt(), reel.getId()),
                (after, count) -> reelRepository.findFeed(viewerId, after.time(), after.id(), count),
                page -> reelMapper.toResponses(viewerId, page));
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ReelResponse> listByAuthor(UUID viewerId, UUID authorId, String cursor, Integer limit) {
        visibilityService.requireCanSeeContentOf(viewerId, authorId);
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return page(viewerId, reelRepository.findByAuthor(authorId, viewerId, from.time(), from.id(), size + 1), size);
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ReelResponse> listBySound(UUID viewerId, UUID soundId, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return page(viewerId, reelRepository.findBySound(soundId, viewerId, from.time(), from.id(), size + 1), size);
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ReelResponse> listSaved(UUID userId, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return page(userId, reelRepository.findSaved(userId, from.time(), from.id(), size + 1), size);
    }

    @Override
    @Transactional
    public LikeResponse like(UUID userId, UUID reelId, String reaction) {
        rateLimiter.check("like", userId, 120, Duration.ofMinutes(1));
        String emoji = Reactions.parse(reaction);
        Reel reel = requireReady(userId, reelId);
        if (reelRepository.insertLike(reelId, userId, emoji) == 1) {
            reelRepository.addLikeCount(reelId, 1);
            notificationService.send(reel.getAuthorId(), userId, NotificationType.REEL_LIKE, NotificationTarget.REEL, reelId);
            publishStats(reelId);
        } else if (reaction != null && !reaction.isBlank()) {
            reelRepository.updateReaction(reelId, userId, emoji);
            publishStats(reelId);
        }
        String current = reelRepository.findMyReactions(userId, List.of(reelId)).stream()
                .map(ReactionRow::getReaction).findFirst().orElse(emoji);
        return new LikeResponse(true, current, reelRepository.findLikeCount(reelId));
    }

    @Override
    @Transactional
    public LikeResponse unlike(UUID userId, UUID reelId) {
        if (!reelRepository.existsById(reelId)) {
            throw ApiException.notFound();
        }
        if (reelRepository.deleteLike(reelId, userId) == 1) {
            reelRepository.addLikeCount(reelId, -1);
            publishStats(reelId);
        }
        boolean visible = reelRepository.findVisible(reelId, userId).isPresent();
        return new LikeResponse(false, null, visible ? reelRepository.findLikeCount(reelId) : 0);
    }

    @Override
    @Transactional
    public SaveResponse save(UUID userId, UUID reelId) {
        requireReady(userId, reelId);
        reelRepository.insertSave(reelId, userId);
        return new SaveResponse(true);
    }

    @Override
    @Transactional
    public SaveResponse unsave(UUID userId, UUID reelId) {
        reelRepository.deleteSave(reelId, userId);
        reelRepository.removeFromCollections(reelId, userId);
        return new SaveResponse(false);
    }

    @Override
    @Transactional
    public ShareResponse share(UUID userId, UUID reelId) {
        rateLimiter.check("share", userId, 60, Duration.ofMinutes(1));
        requireReady(userId, reelId);
        reelRepository.addShare(reelId);
        return new ShareResponse(reelRepository.findShareCount(reelId));
    }

    @Override
    @Transactional
    public void recordViews(UUID viewerId, List<ReelViewRequest> views) {
        rateLimiter.check("reel-views", viewerId, 30, Duration.ofMinutes(1));
        Map<UUID, Long> longest = views.stream()
                .filter(view -> view.watchedMs() >= MIN_WATCHED_MS)
                .collect(Collectors.toMap(ReelViewRequest::reelId, ReelViewRequest::watchedMs, Math::max,
                        LinkedHashMap::new));
        longest.entrySet().stream()
                .limit(MAX_VIEWS_PER_BATCH)
                .forEach(view -> reelRepository.findVisible(view.getKey(), viewerId)
                        .filter(reel -> reel.getStatus() == ReelStatus.READY)
                        .ifPresent(reel -> {
                            reelRepository.addView(reel.getId());
                            long watched = Math.min(view.getValue(), MAX_WATCHED_MS);
                            reelRepository.recordWatch(reel.getId(), viewerId, (int) watched,
                                    watched >= reel.getDurationMs() * COMPLETED_SHARE);
                        }));
    }

    private int keptLength(Integer durationMs, CreateReelRequest request) {
        if (durationMs == null || durationMs <= 0) {
            throw ApiException.rule("The video length is unknown.");
        }
        int start = request.trimStartMs() == null ? 0 : request.trimStartMs();
        int end = request.trimEndMs() == null ? durationMs : request.trimEndMs();
        if (end <= start) {
            throw ApiException.rule("trimEndMs must be after trimStartMs.");
        }
        if (end > durationMs) {
            throw ApiException.rule("trimEndMs is past the end of the video.");
        }
        int length = end - start;
        if (length < MIN_REEL_MS || length > MAX_REEL_MS) {
            throw ApiException.rule("A Reel must be 1 to 90 seconds long. Trim the video to fit.");
        }
        Integer cover = request.coverTimeMs();
        if (cover != null && (cover < start || cover > end)) {
            throw ApiException.rule("coverTimeMs must be inside the kept part of the video.");
        }
        return length;
    }

    private void publishStats(UUID reelId) {
        eventPublisher.publishEvent(new ContentStatsEvent(ContentStatsEvent.REEL, reelId));
    }

    private UUID requirePlace(UUID placeId) {
        placeService.requireExists(placeId);
        return placeId;
    }

    private Reel requireVisible(UUID viewerId, UUID reelId) {
        return reelRepository.findVisible(reelId, viewerId).orElseThrow(ApiException::notFound);
    }

    private Reel requireReady(UUID viewerId, UUID reelId) {
        Reel reel = requireVisible(viewerId, reelId);
        if (reel.getStatus() != ReelStatus.READY) {
            throw ApiException.rule("This Reel is still processing.");
        }
        return reel;
    }

    private CursorPage<ReelResponse> page(UUID viewerId, List<Reel> reels, int size) {
        return CursorPage.of(reels, size, reel -> new Cursor(reel.getCreatedAt(), reel.getId()),
                page -> reelMapper.toResponses(viewerId, page));
    }
}
