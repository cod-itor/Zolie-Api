package com.example.zolieapi.service.impl;

import com.example.zolieapi.common.Cursor;
import com.example.zolieapi.common.CursorPage;
import com.example.zolieapi.common.RankCursor;
import com.example.zolieapi.common.RankedItem;
import com.example.zolieapi.common.RankedPages;
import com.example.zolieapi.dto.response.ExploreItemResponse;
import com.example.zolieapi.dto.response.InterestChipResponse;
import com.example.zolieapi.dto.response.PostResponse;
import com.example.zolieapi.dto.response.ReelResponse;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.mapper.PostMapper;
import com.example.zolieapi.mapper.ReelMapper;
import com.example.zolieapi.model.Interest;
import com.example.zolieapi.model.Post;
import com.example.zolieapi.model.User;
import com.example.zolieapi.repository.DiscoveryRepository;
import com.example.zolieapi.repository.DiscoveryRepository.ExploreRow;
import com.example.zolieapi.repository.InterestRepository;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.security.Viewer;
import com.example.zolieapi.service.FeedService;
import com.example.zolieapi.service.PlaceService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class FeedServiceImpl implements FeedService {

    private static final String FOR_YOU = "for_you";
    private static final String FOLLOWING = "following";
    private static final String NEARBY = "nearby";
    private static final String POST = "post";
    private static final String REEL = "reel";
    private static final int COLD_START_FOLLOWING = 10;
    private static final int INTEREST_CANDIDATES = 150;
    private static final int COLD_START_INTEREST_CANDIDATES = 300;

    private final DiscoveryRepository discoveryRepository;
    private final PostRepository postRepository;
    private final ReelRepository reelRepository;
    private final UserRepository userRepository;
    private final InterestRepository interestRepository;
    private final PlaceService placeService;
    private final PostMapper postMapper;
    private final ReelMapper reelMapper;

    @Override
    @Transactional(readOnly = true)
    public CursorPage<PostResponse> home(UUID viewerId, String tab, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        String chosen = tab == null || tab.isBlank() ? FOR_YOU : tab.trim().toLowerCase();
        return switch (chosen) {
            case FOR_YOU -> forYou(viewerId, cursor, size);
            case FOLLOWING -> chronological(viewerId, cursor, size, discoveryRepository::findFollowingFeed);
            case NEARBY -> chronological(viewerId, cursor, size, discoveryRepository::findNearbyFeed);
            default -> throw ApiException.invalid("tab must be one of: for_you, following, nearby");
        };
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<ExploreItemResponse> explore(UUID viewerId, Integer interestId, String cursor, Integer limit) {
        int size = CursorPage.limit(limit);
        if (interestId != null && !interestRepository.existsById(interestId)) {
            throw ApiException.invalid("interest does not exist");
        }
        RankCursor from = RankCursor.decode(cursor, discoveryRepository::currentTime);
        if (!from.isRanked()) {
            throw ApiException.invalid("cursor is not valid");
        }
        List<ExploreRow> rows = discoveryRepository.rankExplore(viewerId, interestId == null ? 0 : interestId,
                from.anchor());
        List<RankedItem> ranked = RankedPages.spreadAuthors(rows.stream()
                .map(row -> new RankedItem(row.getId(), row.getAuthorId(), null))
                .toList());
        Map<UUID, String> kinds = rows.stream().collect(Collectors.toMap(ExploreRow::getId, ExploreRow::getKind,
                (first, second) -> first));
        int start = Math.min(from.offset(), ranked.size());
        int end = Math.min(start + size, ranked.size());
        List<UUID> ids = ranked.subList(start, end).stream().map(RankedItem::id).toList();
        List<UUID> postIds = ids.stream().filter(id -> POST.equals(kinds.get(id))).toList();
        List<UUID> reelIds = ids.stream().filter(id -> REEL.equals(kinds.get(id))).toList();
        Map<UUID, PostResponse> posts = postMapper.toResponses(viewerId, postRepository.findAllById(postIds)).stream()
                .collect(Collectors.toMap(PostResponse::id, Function.identity()));
        Map<UUID, ReelResponse> reels = reelMapper.toResponses(viewerId, reelRepository.findAllById(reelIds)).stream()
                .collect(Collectors.toMap(ReelResponse::id, Function.identity()));
        List<ExploreItemResponse> items = ids.stream()
                .map(id -> POST.equals(kinds.get(id))
                        ? (posts.containsKey(id) ? new ExploreItemResponse(POST, posts.get(id), null) : null)
                        : (reels.containsKey(id) ? new ExploreItemResponse(REEL, null, reels.get(id)) : null))
                .filter(Objects::nonNull)
                .toList();
        return new CursorPage<>(items, end < ranked.size() ? RankCursor.ranked(from.anchor(), end) : null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<InterestChipResponse> exploreInterests(UUID viewerId) {
        List<Integer> mine = Viewer.isGuest(viewerId) ? List.of()
                : interestRepository.findByUser(viewerId).stream().map(Interest::getId).toList();
        return discoveryRepository.countInterests(viewerId).stream()
                .map(row -> new InterestChipResponse(row.getId(), row.getNameEn(), row.getNameKm(), row.getTotal(),
                        mine.contains(row.getId())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public CursorPage<PostResponse> placePosts(UUID viewerId, UUID placeId, String cursor, Integer limit) {
        placeService.get(placeId);
        int size = CursorPage.limit(limit);
        Cursor from = Cursor.decode(cursor);
        return page(viewerId, discoveryRepository.findByPlace(placeId, viewerId, from.time(), from.id(), size + 1), size);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isColdStart(UUID viewerId) {
        return Viewer.isGuest(viewerId) || userRepository.findById(viewerId)
                .map(User::getFollowingCount)
                .map(following -> following < COLD_START_FOLLOWING)
                .orElse(true);
    }

    private CursorPage<PostResponse> forYou(UUID viewerId, String cursor, int size) {
        RankCursor from = RankCursor.decode(cursor, discoveryRepository::currentTime);
        if (!from.isRanked()) {
            return feedPage(viewerId, postRepository.findFeed(viewerId, from.after().time(), from.after().id(), size + 1),
                    size);
        }
        int interestLimit = isColdStart(viewerId) ? COLD_START_INTEREST_CANDIDATES : INTEREST_CANDIDATES;
        List<RankedItem> ranked = RankedPages.spreadAuthors(
                discoveryRepository.rankPostsForYou(viewerId, from.anchor(), interestLimit).stream()
                        .map(row -> new RankedItem(row.getId(), row.getAuthorId(),
                                RankedPages.position(row.getCreatedMicros(), row.getId())))
                        .toList());
        return RankedPages.page(from, size, ranked, Post::getId, postRepository::findAllById,
                post -> new Cursor(post.getCreatedAt(), post.getId()),
                (after, count) -> postRepository.findFeed(viewerId, after.time(), after.id(), count),
                page -> postMapper.toFeedResponses(viewerId, page));
    }

    private CursorPage<PostResponse> chronological(UUID viewerId, String cursor, int size, ChronologicalQuery query) {
        Cursor from = Cursor.decode(cursor);
        return feedPage(viewerId, query.find(viewerId, from.time(), from.id(), size + 1), size);
    }

    private CursorPage<PostResponse> page(UUID viewerId, List<Post> posts, int size) {
        return CursorPage.of(posts, size, post -> new Cursor(post.getCreatedAt(), post.getId()),
                page -> postMapper.toResponses(viewerId, page));
    }

    private CursorPage<PostResponse> feedPage(UUID viewerId, List<Post> posts, int size) {
        return CursorPage.of(posts, size, post -> new Cursor(post.getCreatedAt(), post.getId()),
                page -> postMapper.toFeedResponses(viewerId, page));
    }

    @FunctionalInterface
    private interface ChronologicalQuery {

        List<Post> find(UUID viewer, Instant time, UUID id, int limit);
    }
}
