package com.example.zolieapi.service.impl;

import com.example.zolieapi.mapper.SettingsMapper;
import com.example.zolieapi.model.User;
import com.example.zolieapi.repository.AccountDataRepository;
import com.example.zolieapi.repository.AccountDataRepository.MediaRow;
import com.example.zolieapi.repository.AccountDataRepository.Section;
import com.example.zolieapi.repository.UserRepository;
import com.example.zolieapi.service.MediaService;
import com.example.zolieapi.service.StorageService;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectWriter;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataExportWriter {

    private static final int PAGE = 500;
    private static final long MAX_MEDIA_BYTES = 200L * 1024 * 1024;
    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;
    private static final String README = """
            Your Zolie data
            ===============

            profile.json         Your profile and interests
            settings.json        Your settings, notification switches and hidden words
            posts.json           Your posts. Photos and videos are in media/ while the download stays under 200 MB;
                                 every item also has a link, which may stop working after a while.
            reels.json           Your Reels with links to the videos
            comments.json        Comments you wrote
            messages.json        Messages you sent
            followers.json       People who follow you
            following.json       People you follow
            saved.json           Posts and Reels you saved, with the collection name
            stories.json         Your stories, including the ones in your archive, with links to the photos and videos
            highlights.json      Your highlights and the stories in each one
            story-reactions.json Reactions you sent to other people's stories
            muted.json           Accounts you muted and what you muted
            restricted.json      Accounts you restricted
            dating-profile.json  Your dating profile and prompt answers, if you have one

            Keep this file private: it holds your personal data.
            """;

    private final AccountDataRepository dataRepository;
    private final UserRepository userRepository;
    private final SettingsMapper settingsMapper;
    private final MediaService mediaService;
    private final StorageService storageService;
    private final ObjectWriter json = JsonMapper.builder().build().writerWithDefaultPrettyPrinter();

    public void write(UUID userId, Path target) throws IOException {
        User user = userRepository.findById(userId).orElseThrow();
        Path mediaFolder = Files.createTempDirectory("zolie-export-media-");
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(target)))) {
            text(zip, "README.txt", README);
            Map<String, Object> profile = new LinkedHashMap<>(dataRepository.profile(userId));
            profile.put("avatarUrl", mediaService.url(user.getProfilePhotoId()));
            profile.put("coverUrl", mediaService.url(user.getCoverPhotoId()));
            profile.put("interests", dataRepository.interests(userId));
            document(zip, "profile.json", profile);
            Map<String, Object> settings = new LinkedHashMap<>();
            settings.put("settings", settingsMapper.toResponse(user));
            settings.put("notifications", dataRepository.notificationPreferences(userId).orElse(Map.of()));
            settings.put("hiddenWords", dataRepository.hiddenWords(userId));
            document(zip, "settings.json", settings);

            List<MediaFile> files = new ArrayList<>();
            section(zip, "posts.json", Section.POSTS, userId, rows -> attachPostMedia(rows, mediaFolder, files));
            for (MediaFile file : files) {
                zip.putNextEntry(new ZipEntry(file.entry()));
                Files.copy(file.path(), zip);
                zip.closeEntry();
                Files.deleteIfExists(file.path());
            }
            section(zip, "reels.json", Section.REELS, userId,
                    rows -> attachUrls(rows, List.of("videoId", "thumbnailId")));
            section(zip, "comments.json", Section.COMMENTS, userId, rows -> {
            });
            section(zip, "messages.json", Section.MESSAGES, userId, rows -> attachUrls(rows, List.of("mediaId")));
            section(zip, "followers.json", Section.FOLLOWERS, userId, rows -> {
            });
            section(zip, "following.json", Section.FOLLOWING, userId, rows -> {
            });
            section(zip, "saved.json", Section.SAVED, userId, rows -> {
            });
            section(zip, "stories.json", Section.STORIES, userId, rows -> attachUrls(rows, List.of("mediaId")));
            document(zip, "highlights.json", highlights(userId));
            section(zip, "story-reactions.json", Section.STORY_REACTIONS, userId, rows -> {
            });
            section(zip, "muted.json", Section.MUTED, userId, rows -> {
            });
            section(zip, "restricted.json", Section.RESTRICTED, userId, rows -> {
            });
            dataRepository.datingProfile(userId).ifPresent(dating -> {
                Map<String, Object> document = new LinkedHashMap<>(dating);
                document.put("prompts", dataRepository.datingPromptAnswers(userId));
                try {
                    document(zip, "dating-profile.json", document);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
        } finally {
            deleteFolder(mediaFolder);
        }
    }

    private void section(ZipOutputStream zip, String name, Section section, UUID userId,
                         Consumer<List<Map<String, Object>>> enrich) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        write(zip, "[");
        Instant afterTime = AccountDataRepository.FIRST;
        UUID afterId = AccountDataRepository.FIRST_ID;
        boolean first = true;
        while (true) {
            List<Map<String, Object>> rows = dataRepository.page(section, userId, afterTime, afterId, PAGE);
            if (rows.isEmpty()) {
                break;
            }
            enrich.accept(rows);
            for (Map<String, Object> row : rows) {
                write(zip, first ? "\n" : ",\n");
                zip.write(json.writeValueAsBytes(row));
                first = false;
            }
            Map<String, Object> last = rows.getLast();
            afterTime = Instant.parse((String) last.get("createdAt"));
            afterId = UUID.fromString((String) last.get("id"));
            if (rows.size() < PAGE) {
                break;
            }
        }
        write(zip, "\n]\n");
        zip.closeEntry();
    }

    private List<Map<String, Object>> highlights(UUID userId) {
        List<Map<String, Object>> highlights = dataRepository.highlights(userId).stream()
                .map(LinkedHashMap::new)
                .collect(Collectors.toList());
        List<Map<String, Object>> stories = dataRepository.highlightStories(userId).stream()
                .map(LinkedHashMap::new)
                .collect(Collectors.toList());
        attachUrls(highlights, List.of("coverMediaId"));
        attachUrls(stories, List.of("mediaId"));
        Map<Object, List<Map<String, Object>>> storiesByHighlight = stories.stream()
                .collect(Collectors.groupingBy(story -> story.remove("highlightId")));
        highlights.forEach(highlight -> highlight.put("stories",
                storiesByHighlight.getOrDefault(highlight.get("id"), List.of())));
        return highlights;
    }

    private void attachPostMedia(List<Map<String, Object>> posts, Path mediaFolder, List<MediaFile> files) {
        List<UUID> postIds = posts.stream().map(post -> UUID.fromString((String) post.get("id"))).toList();
        List<MediaRow> media = dataRepository.postMedia(postIds);
        Map<UUID, String> urls = mediaService.urls(media.stream().map(MediaRow::mediaId).toList());
        Map<UUID, List<MediaRow>> byPost = media.stream().collect(Collectors.groupingBy(MediaRow::postId));
        long used = files.stream().mapToLong(MediaFile::size).sum();
        for (Map<String, Object> post : posts) {
            List<Map<String, Object>> items = new ArrayList<>();
            for (MediaRow row : byPost.getOrDefault(UUID.fromString((String) post.get("id")), List.of())) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("mediaId", row.mediaId().toString());
                item.put("kind", row.kind());
                item.put("mimeType", row.mimeType());
                item.put("sizeBytes", row.sizeBytes());
                item.put("url", urls.get(row.mediaId()));
                long size = row.sizeBytes() == null ? Long.MAX_VALUE : row.sizeBytes();
                if (size <= MAX_FILE_BYTES && used + size <= MAX_MEDIA_BYTES) {
                    String entry = "media/" + row.mediaId() + extension(row.objectKey());
                    Path copy = mediaFolder.resolve(row.mediaId().toString());
                    if (download(row.objectKey(), copy)) {
                        files.add(new MediaFile(copy, entry, size));
                        used += size;
                        item.put("file", entry);
                    }
                }
                items.add(item);
            }
            post.put("media", items);
        }
    }

    private void attachUrls(List<Map<String, Object>> rows, List<String> columns) {
        List<UUID> mediaIds = rows.stream()
                .flatMap(row -> columns.stream().map(row::get))
                .filter(Objects::nonNull)
                .map(value -> UUID.fromString((String) value))
                .toList();
        Map<UUID, String> urls = mediaService.urls(mediaIds);
        for (Map<String, Object> row : rows) {
            for (String column : columns) {
                Object value = row.get(column);
                String url = value == null ? null : urls.get(UUID.fromString((String) value));
                row.put(column.substring(0, column.length() - 2) + "Url", url);
            }
        }
    }

    private boolean download(String objectKey, Path target) {
        try {
            storageService.download(objectKey, target);
            return true;
        } catch (RuntimeException e) {
            log.debug("Export keeps only a link for {}: {}", objectKey, e.getMessage());
            return false;
        }
    }

    private void document(ZipOutputStream zip, String name, Object value) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(json.writeValueAsBytes(value));
        zip.closeEntry();
    }

    private void text(ZipOutputStream zip, String name, String value) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        write(zip, value);
        zip.closeEntry();
    }

    private static void write(OutputStream out, String value) throws IOException {
        out.write(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String extension(String objectKey) {
        int dot = objectKey.lastIndexOf('.');
        int slash = objectKey.lastIndexOf('/');
        return dot > slash ? objectKey.substring(dot) : "";
    }

    private static void deleteFolder(Path folder) {
        try (var paths = Files.walk(folder)) {
            paths.sorted((first, second) -> second.compareTo(first)).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    log.warn("Could not delete a temporary export file: {}", e.getMessage());
                }
            });
        } catch (IOException e) {
            log.warn("Could not clean the temporary export folder: {}", e.getMessage());
        }
    }

    private record MediaFile(Path path, String entry, long size) {
    }
}
