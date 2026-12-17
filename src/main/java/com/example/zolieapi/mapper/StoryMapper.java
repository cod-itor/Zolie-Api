package com.example.zolieapi.mapper;

import com.example.zolieapi.common.Enums;
import com.example.zolieapi.dto.response.MediaItemResponse;
import com.example.zolieapi.dto.response.PostResponse;
import com.example.zolieapi.dto.response.ReelResponse;
import com.example.zolieapi.dto.response.StickerOptionResponse;
import com.example.zolieapi.dto.response.StickerResponse;
import com.example.zolieapi.dto.response.StoryResponse;
import com.example.zolieapi.dto.response.UserSummaryResponse;
import com.example.zolieapi.model.Post;
import com.example.zolieapi.model.Reel;
import com.example.zolieapi.model.Story;
import com.example.zolieapi.model.StorySticker;
import com.example.zolieapi.model.StoryStickerResponse;
import com.example.zolieapi.model.enums.StickerType;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.repository.StoryRepository;
import com.example.zolieapi.repository.StoryRepository.MyReactionRow;
import com.example.zolieapi.repository.StoryStickerRepository;
import com.example.zolieapi.repository.StoryStickerRepository.OptionRow;
import com.example.zolieapi.repository.StoryStickerResponseRepository;
import com.example.zolieapi.service.MediaService;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StoryMapper {

    private final StoryRepository storyRepository;
    private final StoryStickerRepository stickerRepository;
    private final StoryStickerResponseRepository responseRepository;
    private final PostRepository postRepository;
    private final ReelRepository reelRepository;
    private final PostMapper postMapper;
    private final ReelMapper reelMapper;
    private final MediaService mediaService;
    private final UserMapper userMapper;

    public List<StoryResponse> toResponses(UUID viewerId, List<Story> stories) {
        if (stories.isEmpty()) {
            return List.of();
        }
        List<UUID> storyIds = stories.stream().map(Story::getId).toList();
        List<StorySticker> stickers = stickerRepository.findByStoryIdInOrderByCreatedAtAsc(storyIds);
        List<UUID> stickerIds = stickers.stream().map(StorySticker::getId).toList();
        Map<UUID, UserSummaryResponse> users = userMapper.summariesById(Stream.concat(
                stories.stream().map(Story::getAuthorId),
                stickers.stream().map(StorySticker::getMentionedUserId).filter(Objects::nonNull)).toList());
        Map<UUID, MediaItemResponse> media = mediaService.items(stories.stream().map(Story::getMediaId).toList());
        Set<UUID> seen = new HashSet<>(storyRepository.findSeenIds(viewerId, storyIds));
        Map<UUID, String> myReactions = storyRepository.findMyReactions(viewerId, storyIds).stream()
                .collect(Collectors.toMap(MyReactionRow::getStoryId, MyReactionRow::getReaction));
        Map<UUID, StoryStickerResponse> myAnswers = stickerIds.isEmpty() ? Map.of() : responseRepository
                .findByResponderIdAndStickerIdIn(viewerId, stickerIds).stream()
                .collect(Collectors.toMap(StoryStickerResponse::getStickerId, Function.identity()));
        Map<UUID, List<OptionRow>> options = stickerIds.isEmpty() ? Map.of() : stickerRepository.findOptions(stickerIds)
                .stream().collect(Collectors.groupingBy(OptionRow::getStickerId));
        Map<UUID, List<StorySticker>> stickersByStory = stickers.stream()
                .collect(Collectors.groupingBy(StorySticker::getStoryId));
        Map<UUID, PostResponse> sharedPosts = sharedPosts(viewerId, stories);
        Map<UUID, ReelResponse> sharedReels = sharedReels(viewerId, stories);

        return stories.stream()
                .filter(story -> story.getSharedPostId() == null || sharedPosts.containsKey(story.getSharedPostId()))
                .filter(story -> story.getSharedReelId() == null || sharedReels.containsKey(story.getSharedReelId()))
                .map(story -> {
                    boolean mine = story.getAuthorId().equals(viewerId);
                    List<StickerResponse> stickerResponses = stickersByStory.getOrDefault(story.getId(), List.of()).stream()
                            .map(sticker -> toSticker(sticker, myAnswers.get(sticker.getId()), mine,
                                    options.getOrDefault(sticker.getId(), List.of()),
                                    users.get(sticker.getMentionedUserId())))
                            .toList();
                    return new StoryResponse(story.getId(), users.get(story.getAuthorId()), media.get(story.getMediaId()),
                            story.getTextContent(), story.getTextBackground(), sharedPosts.get(story.getSharedPostId()),
                            Enums.value(story.getAudience()), mine || seen.contains(story.getId()), mine,
                            mine ? story.getViewCount() : null, stickerResponses, story.getCreatedAt(),
                            story.getExpiresAt(), sharedReels.get(story.getSharedReelId()), myReactions.get(story.getId()));
                })
                .toList();
    }

    public StickerResponse toSticker(StorySticker sticker, StoryStickerResponse mine, boolean isAuthor,
                                     List<OptionRow> options, UserSummaryResponse mentionedUser) {
        Integer myOption = mine == null ? null : mine.getOptionIndex();
        boolean answered = mine != null
                && (mine.getAnswerText() != null || mine.getSliderValue() != null || myOption != null);
        boolean reminderSet = mine != null && mine.isRemindMe();
        boolean choice = sticker.getType() == StickerType.POLL || sticker.getType() == StickerType.QUIZ;
        boolean quiz = sticker.getType() == StickerType.QUIZ;
        boolean showResults = isAuthor || myOption != null;
        return new StickerResponse(sticker.getId(), Enums.value(sticker.getType()), sticker.getPrompt(), sticker.getEmoji(),
                sticker.getCountdownEndsAt(), sticker.getPosX(), sticker.getPosY(), sticker.getScale(),
                sticker.getRotationDeg(), answered, reminderSet, isAuthor ? sticker.getResponseCount() : null,
                choice ? toOptions(options, showResults) : null,
                myOption,
                quiz && showResults ? sticker.getCorrectOption() : null,
                quiz && myOption != null ? myOption.equals(sticker.getCorrectOption()) : null,
                sticker.getLinkUrl(),
                mentionedUser);
    }

    private List<StickerOptionResponse> toOptions(List<OptionRow> options, boolean showResults) {
        int total = options.stream().mapToInt(OptionRow::getVoteCount).sum();
        return options.stream()
                .map(option -> new StickerOptionResponse(option.getPosition(), option.getText(),
                        showResults ? option.getVoteCount() : null,
                        showResults ? (total == 0 ? 0 : Math.round(100f * option.getVoteCount() / total)) : null))
                .toList();
    }

    private Map<UUID, PostResponse> sharedPosts(UUID viewerId, List<Story> stories) {
        List<Post> posts = stories.stream().map(Story::getSharedPostId).filter(Objects::nonNull).distinct()
                .map(postId -> postRepository.findVisible(postId, viewerId)).flatMap(Optional::stream).toList();
        return postMapper.toResponses(viewerId, posts).stream()
                .collect(Collectors.toMap(PostResponse::id, Function.identity()));
    }

    private Map<UUID, ReelResponse> sharedReels(UUID viewerId, List<Story> stories) {
        List<Reel> reels = stories.stream().map(Story::getSharedReelId).filter(Objects::nonNull).distinct()
                .map(reelId -> reelRepository.findVisible(reelId, viewerId)).flatMap(Optional::stream).toList();
        return reelMapper.toResponses(viewerId, reels).stream()
                .collect(Collectors.toMap(ReelResponse::id, Function.identity()));
    }
}
