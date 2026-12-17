package com.example.zolieapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.zolieapi.dto.request.WatchRequest;
import com.example.zolieapi.exception.ApiException;
import com.example.zolieapi.repository.PostRepository;
import com.example.zolieapi.repository.ReelRepository;
import com.example.zolieapi.service.WatchService.Target;
import com.example.zolieapi.service.WatchService.Watcher;
import com.example.zolieapi.service.impl.WatchServiceImpl;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WatchServiceImplTest {

    private PostRepository postRepository;
    private ReelRepository reelRepository;
    private WatchServiceImpl service;
    private final UUID user = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        postRepository = mock(PostRepository.class);
        reelRepository = mock(ReelRepository.class);
        when(postRepository.findVisibleIds(any(), any()))
                .thenAnswer(call -> new ArrayList<UUID>(call.<Collection<UUID>>getArgument(0)));
        when(reelRepository.findVisibleIds(any(), any()))
                .thenAnswer(call -> new ArrayList<UUID>(call.<Collection<UUID>>getArgument(0)));
        service = new WatchServiceImpl(postRepository, reelRepository);
    }

    private List<UUID> ids(int count) {
        return IntStream.range(0, count).mapToObj(i -> UUID.randomUUID()).toList();
    }

    private Target post(UUID id) {
        return new Target("post", id);
    }

    @Test
    void limitIsFiftyTotalAndDuplicatesCountOnce() {
        assertThat(service.watch(user, "s1", new WatchRequest(ids(30), ids(20)))).hasSize(50);
        assertThatThrownBy(() -> service.watch(user, "s1", new WatchRequest(ids(30), ids(21))))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getCode().name()).isEqualTo("VALIDATION_FAILED"));

        UUID id = UUID.randomUUID();
        List<UUID> duplicated = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            duplicated.add(id);
        }
        assertThat(service.watch(user, "s2", new WatchRequest(duplicated, null))).containsExactly(post(id));
    }

    @Test
    void newRequestReplacesAndEmptyClears() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        service.watch(user, "s1", new WatchRequest(List.of(first), null));
        service.watch(user, "s1", new WatchRequest(List.of(second), null));

        assertThat(service.isWatched(post(first))).isFalse();
        assertThat(service.watchers(post(second))).containsExactly(new Watcher(user, "s1"));

        service.watch(user, "s1", new WatchRequest(null, null));

        assertThat(service.isWatched(post(second))).isFalse();
    }

    @Test
    void invisibleIdsAreDropped() {
        UUID visible = UUID.randomUUID();
        UUID hidden = UUID.randomUUID();
        org.mockito.Mockito.doReturn(List.of(visible)).when(postRepository).findVisibleIds(any(), any());

        assertThat(service.watch(user, "s1", new WatchRequest(List.of(visible, hidden), null)))
                .containsExactly(post(visible));
        assertThat(service.isWatched(post(hidden))).isFalse();
    }

    @Test
    void clearRemovesOnlyThatSession() {
        UUID shared = UUID.randomUUID();
        UUID only = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        service.watch(user, "s1", new WatchRequest(List.of(shared, only), null));
        service.watch(other, "s2", new WatchRequest(List.of(shared), null));

        service.clear("s1");

        assertThat(service.isWatched(post(only))).isFalse();
        assertThat(service.watchers(post(shared))).containsExactly(new Watcher(other, "s2"));
    }
}
