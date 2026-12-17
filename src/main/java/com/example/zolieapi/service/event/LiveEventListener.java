package com.example.zolieapi.service.event;

import com.example.zolieapi.config.AsyncConfig;
import com.example.zolieapi.dto.response.NewCommentEventResponse;
import com.example.zolieapi.dto.response.NewPostEventResponse;
import com.example.zolieapi.dto.response.PollEventResponse;
import com.example.zolieapi.dto.response.PostRemovedEventResponse;
import com.example.zolieapi.dto.response.PresenceEventResponse;
import com.example.zolieapi.dto.response.ReelStatusEventResponse;
import com.example.zolieapi.dto.response.StatsEventResponse;
import com.example.zolieapi.dto.response.StoryEventResponse;
import com.example.zolieapi.model.PollOption;
import com.example.zolieapi.model.Post;
import com.example.zolieapi.model.Reel;
import com.example.zolieapi.model.Story;
import com.example.zolieapi.model.User;
import com.example.zolieapi.model.enums.AccountStatus;
import com.example.zolieapi.model.enums.PostType;
import com.example.zolieapi.repository.BlockRepository;
import com.example.zolieapi.repository.ConversationParticipantRepository;
import com.example.zolieapi.repository.PollOptionRepository;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.PostRepository.ReactionCountRow;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.LiveAudienceService;
import com.example.zolieapi.service.WatchService;
import com.example.zolieapi.service.WatchService.Target;
import com.example.zolieapi.service.WatchService.Watcher;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class LiveEventListener {

    private static final String FEED_QUEUE = "/queue/feed";
    private static final String STORIES_QUEUE = "/queue/stories";
    private static final String POSTS_QUEUE = "/queue/posts";
    private static final String MEDIA_QUEUE = "/queue/media";
    private static final String PRESENCE_QUEUE = "/queue/presence";
    private static final String STATS = "stats";
    private static final String NEW_COMMENT = "new_comment";
    private static final String POLL = "poll";
    private static final String REEL_STATUS = "reel_status";
    private static final String PRESENCE = "presence";
    private static final int TOP_REACTIONS = 3;
    private static final Duration COALESCE_WINDOW = Duration.ofMillis(500);

    private final SimpMessagingTemplate messagingTemplate;
    private final SimpUserRegistry userRegistry;
    private final LiveAudienceService audienceService;
    private final WatchService watchService;
    private final UserRepository userRepository;
    private final BlockRepository blockRepository;
    private final PostRepository postRepository;
    private final ReelRepository reelRepository;
    private final PollOptionRepository pollOptionRepository;
    private final ConversationParticipantRepository participantRepository;
    private final TaskScheduler taskScheduler;
    private final Executor realtimeExecutor;

    private final Set<Target> pendingStats = ConcurrentHashMap.newKeySet();
    private final Set<UUID> pendingPolls = ConcurrentHashMap.newKeySet();

    @Async(AsyncConfig.REALTIME_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onPostFeed(PostFeedEvent event) {
        Post post = event.post();
        boolean created = PostFeedEvent.NEW_POST.equals(event.type());
        if (created && !isActive(post.getAuthorId())) {
            return;
        }
        Object payload = created
                ? new NewPostEventResponse(PostFeedEvent.NEW_POST, post.getId(), post.getAuthorId(), post.getCreatedAt())
                : new PostRemovedEventResponse(PostFeedEvent.POST_REMOVED, post.getId());
        sendToConnected(audienceService.postAudience(post.getAuthorId(), post.getVisibility()), FEED_QUEUE, payload);
    }

    @Async(AsyncConfig.REALTIME_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onStoryFeed(StoryFeedEvent event) {
        Story story = event.story();
        if (StoryFeedEvent.NEW_STORY.equals(event.type()) && !isActive(story.getAuthorId())) {
            return;
        }
        sendToConnected(audienceService.storyAudience(story.getAuthorId(), story.getAudience()), STORIES_QUEUE,
                new StoryEventResponse(event.type(), story.getId(), story.getAuthorId()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onContentStats(ContentStatsEvent event) {
        Target target = new Target(event.targetType(), event.id());
        if (watchService.isWatched(target) && pendingStats.add(target)) {
            later(() -> flushStats(target));
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPollVoted(PollVotedEvent event) {
        Target target = new Target(WatchService.POST, event.postId());
        if (watchService.isWatched(target) && pendingPolls.add(event.postId())) {
            later(() -> flushPoll(event.postId()));
        }
    }

    @Async(AsyncConfig.REALTIME_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public void onCommentCreated(CommentCreatedEvent event) {
        List<Watcher> watchers = watchService.watchers(new Target(event.targetType(), event.id()));
        if (watchers.isEmpty()) {
            return;
        }
        Set<UUID> blocked = blockedAmong(event.commenterId(), watchers);
        NewCommentEventResponse response = new NewCommentEventResponse(NEW_COMMENT, event.targetType(), event.id(),
                event.commentId(), event.parentId());
        watchers.stream()
                .filter(watcher -> !blocked.contains(watcher.userId()))
                .forEach(watcher -> sendToSession(watcher, POSTS_QUEUE, response));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onReelStatus(ReelStatusEvent event) {
        send(event.authorId(), MEDIA_QUEUE, new ReelStatusEventResponse(REEL_STATUS, event.reelId(), event.status()));
    }

    @Async(AsyncConfig.REALTIME_EXECUTOR)
    @EventListener
    @Transactional
    public void onPresenceChanged(PresenceChangedEvent event) {
        userRepository.touchLastActive(event.userId());
        boolean showsStatus = userRepository.findById(event.userId()).map(User::isShowOnlineStatus).orElse(false);
        if (!showsStatus) {
            return;
        }
        sendToConnected(participantRepository.findPresencePartners(event.userId()), PRESENCE_QUEUE,
                new PresenceEventResponse(PRESENCE, event.userId(), event.online(), Instant.now()));
    }

    private void later(Runnable task) {
        taskScheduler.schedule(() -> realtimeExecutor.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException e) {
                log.warn("Live update failed: {}", e.getMessage());
            }
        }), Instant.now().plus(COALESCE_WINDOW));
    }

    private void flushStats(Target target) {
        pendingStats.remove(target);
        List<Watcher> watchers = watchService.watchers(target);
        if (watchers.isEmpty()) {
            return;
        }
        Optional<Stats> found = WatchService.POST.equals(target.type()) ? postStats(target.id()) : reelStats(target.id());
        if (found.isEmpty()) {
            return;
        }
        Stats stats = found.get();
        StatsEventResponse full = new StatsEventResponse(STATS, target.type(), target.id(), stats.likeCount(),
                stats.commentCount(), stats.topReactions());
        StatsEventResponse hidden = new StatsEventResponse(STATS, target.type(), target.id(), 0,
                stats.commentCount(), List.of());
        Set<UUID> blocked = blockedAmong(stats.authorId(), watchers);
        watchers.stream()
                .filter(watcher -> !blocked.contains(watcher.userId()))
                .forEach(watcher -> sendToSession(watcher, POSTS_QUEUE,
                        stats.hideLikeCount() && !watcher.userId().equals(stats.authorId()) ? hidden : full));
    }

    private Optional<Stats> postStats(UUID postId) {
        return postRepository.findById(postId)
                .filter(post -> post.getDeletedAt() == null)
                .map(post -> new Stats(post.getAuthorId(), post.getLikeCount(), post.getCommentCount(),
                        topReactions(postRepository.countReactions(List.of(postId))), post.isHideLikeCount()));
    }

    private Optional<Stats> reelStats(UUID reelId) {
        return reelRepository.findById(reelId)
                .filter(reel -> reel.getDeletedAt() == null)
                .map(reel -> new Stats(reel.getAuthorId(), reel.getLikeCount(), reel.getCommentCount(),
                        topReactions(reelRepository.countReactions(List.of(reelId))), false));
    }

    private List<String> topReactions(List<ReactionCountRow> rows) {
        return rows.stream().map(ReactionCountRow::getReaction).limit(TOP_REACTIONS).toList();
    }

    private void flushPoll(UUID postId) {
        pendingPolls.remove(postId);
        List<Watcher> watchers = watchService.watchers(new Target(WatchService.POST, postId));
        if (watchers.isEmpty()) {
            return;
        }
        Optional<Post> found = postRepository.findById(postId)
                .filter(post -> post.getDeletedAt() == null && post.getType() == PostType.POLL);
        if (found.isEmpty()) {
            return;
        }
        Post post = found.get();
        List<PollOption> options = pollOptionRepository.findByPostIdInOrderByPostIdAscPositionAsc(Set.of(postId));
        long total = options.stream().mapToLong(PollOption::getVoteCount).sum();
        PollEventResponse response = new PollEventResponse(POLL, postId, total, options.stream()
                .map(option -> new PollEventResponse.Option(option.getId(), option.getVoteCount(),
                        total == 0 ? 0 : Math.round(100f * option.getVoteCount() / total)))
                .toList());
        Set<UUID> blocked = blockedAmong(post.getAuthorId(), watchers);
        Set<UUID> allowed = resultsVisibleTo(post, watchers);
        watchers.stream()
                .filter(watcher -> !blocked.contains(watcher.userId()))
                .filter(watcher -> allowed == null || allowed.contains(watcher.userId()))
                .forEach(watcher -> sendToSession(watcher, POSTS_QUEUE, response));
    }

    private Set<UUID> resultsVisibleTo(Post post, List<Watcher> watchers) {
        boolean ended = post.getPollEndsAt() != null && !post.getPollEndsAt().isAfter(Instant.now());
        if (post.isPollShowResultsFirst() || ended) {
            return null;
        }
        Set<UUID> allowed = new HashSet<>(pollOptionRepository.findVoters(post.getId(), userIds(watchers)));
        allowed.add(post.getAuthorId());
        return allowed;
    }

    private Set<UUID> blockedAmong(UUID userId, List<Watcher> watchers) {
        return new HashSet<>(blockRepository.findBlockedAmong(userId, userIds(watchers)));
    }

    private Set<UUID> userIds(Collection<Watcher> watchers) {
        Set<UUID> ids = new HashSet<>();
        watchers.forEach(watcher -> ids.add(watcher.userId()));
        return ids;
    }

    private boolean isActive(UUID userId) {
        return userRepository.findById(userId)
                .filter(user -> user.getStatus() == AccountStatus.ACTIVE && user.getDeletedAt() == null)
                .isPresent();
    }

    private void sendToConnected(Collection<UUID> userIds, String queue, Object payload) {
        userIds.stream()
                .filter(userId -> userRegistry.getUser(userId.toString()) != null)
                .forEach(userId -> send(userId, queue, payload));
    }

    private void send(UUID userId, String queue, Object payload) {
        messagingTemplate.convertAndSendToUser(userId.toString(), queue, payload);
    }

    private void sendToSession(Watcher watcher, String queue, Object payload) {
        SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setSessionId(watcher.sessionId());
        headers.setLeaveMutable(true);
        messagingTemplate.convertAndSendToUser(watcher.userId().toString(), queue, payload, headers.getMessageHeaders());
    }

    private record Stats(UUID authorId, long likeCount, long commentCount, List<String> topReactions,
                         boolean hideLikeCount) {
    }
}
