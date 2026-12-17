package com.example.zolieapi.service.impl;

import com.example.zolieapi.service.LinkPreviewService;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class LinkPreviewServiceImpl implements LinkPreviewService {

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
    private static final Pattern META = Pattern.compile("<meta\\s[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTRIBUTE =
            Pattern.compile("([a-zA-Z:_-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", Pattern.DOTALL);
    private static final Pattern TITLE = Pattern.compile("<title[^>]*>(.*?)</title>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern NUMERIC_ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]+);");
    private static final Pattern CHARSET = Pattern.compile("charset=\"?([\\w.:-]+)", Pattern.CASE_INSENSITIVE);
    private static final String TRAILING_PUNCTUATION = ".,;:!?)]}";
    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_REDIRECTS = 3;
    private static final int MAX_URL = 2048;
    private static final int MAX_TITLE = 300;
    private static final int MAX_DESCRIPTION = 500;
    private static final int CACHE_SIZE = 1000;
    private static final long CACHE_TTL_MS = Duration.ofHours(6).toMillis();
    private static final long FAILURE_TTL_MS = Duration.ofMinutes(5).toMillis();

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private final Map<String, Cached> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Cached> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    @Override
    public Optional<String> firstUrl(String text) {
        if (text == null) {
            return Optional.empty();
        }
        Matcher matcher = URL.matcher(text);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String url = matcher.group();
        while (!url.isEmpty() && TRAILING_PUNCTUATION.indexOf(url.charAt(url.length() - 1)) >= 0) {
            url = url.substring(0, url.length() - 1);
        }
        return url.length() > MAX_URL ? Optional.empty() : Optional.of(url);
    }

    @Override
    public Optional<LinkPreview> fetch(String url) {
        synchronized (cache) {
            Cached cached = cache.get(url);
            if (cached != null && cached.expiresAt() > System.currentTimeMillis()) {
                return cached.preview();
            }
        }
        Optional<LinkPreview> preview = load(url);
        synchronized (cache) {
            cache.put(url, new Cached(preview,
                    System.currentTimeMillis() + (preview.isPresent() ? CACHE_TTL_MS : FAILURE_TTL_MS)));
        }
        return preview;
    }

    private Optional<LinkPreview> load(String url) {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        try {
            URI current = URI.create(url);
            for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
                if (!isPublicHttp(current)) {
                    return Optional.empty();
                }
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    return Optional.empty();
                }
                HttpRequest request = HttpRequest.newBuilder(current)
                        .timeout(Duration.ofNanos(remaining))
                        .header("User-Agent", "ZolieLinkPreview/1.0")
                        .header("Accept", "text/html,application/xhtml+xml")
                        .GET()
                        .build();
                CompletableFuture<HttpResponse<byte[]>> future = client.sendAsync(request, this::handle);
                HttpResponse<byte[]> response;
                try {
                    response = future.get(remaining, TimeUnit.NANOSECONDS);
                } catch (TimeoutException e) {
                    future.cancel(true);
                    return Optional.empty();
                }
                int status = response.statusCode();
                if (status >= 300 && status < 400) {
                    Optional<String> location = response.headers().firstValue("Location");
                    if (location.isEmpty()) {
                        return Optional.empty();
                    }
                    current = current.resolve(location.get().trim());
                    continue;
                }
                if (status != 200 || response.body() == null || response.body().length == 0) {
                    return Optional.empty();
                }
                return parse(current, new String(response.body(), charsetOf(response)));
            }
            return Optional.empty();
        } catch (IllegalArgumentException | ExecutionException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private HttpResponse.BodySubscriber<byte[]> handle(HttpResponse.ResponseInfo info) {
        String type = info.headers().firstValue("Content-Type").orElse("").toLowerCase(Locale.ROOT);
        boolean html = type.startsWith("text/html") || type.startsWith("application/xhtml+xml");
        if (info.statusCode() != 200 || !html) {
            return HttpResponse.BodySubscribers.replacing(new byte[0]);
        }
        return new LimitedBody();
    }

    private Charset charsetOf(HttpResponse<?> response) {
        String type = response.headers().firstValue("Content-Type").orElse("");
        Matcher matcher = CHARSET.matcher(type);
        if (matcher.find()) {
            try {
                return Charset.forName(matcher.group(1));
            } catch (IllegalArgumentException e) {
                return StandardCharsets.UTF_8;
            }
        }
        return StandardCharsets.UTF_8;
    }

    boolean isPublicHttp(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return false;
        }
        int port = uri.getPort();
        if (port != -1 && port != 80 && port != 443) {
            return false;
        }
        String host = uri.getHost();
        if (host == null || host.isBlank() || uri.getUserInfo() != null) {
            return false;
        }
        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                return false;
            }
            for (InetAddress address : addresses) {
                if (!isPublic(address)) {
                    return false;
                }
            }
            return true;
        } catch (UnknownHostException | SecurityException e) {
            return false;
        }
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            return isPublicV4(bytes);
        }
        if (address instanceof Inet6Address) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            if ((first & 0xfe) == 0xfc || first == 0xff) {
                return false;
            }
            if (first == 0x20 && second == 0x02) {
                return false;
            }
            if (first == 0x20 && second == 0x01 && bytes[2] == 0 && bytes[3] == 0) {
                return false;
            }
            if (first == 0x00 && second == 0x64 && (bytes[2] & 0xff) == 0xff && (bytes[3] & 0xff) == 0x9b) {
                return false;
            }
            boolean mappedOrCompatible = true;
            for (int index = 0; index < 10; index++) {
                if (bytes[index] != 0) {
                    mappedOrCompatible = false;
                    break;
                }
            }
            if (mappedOrCompatible) {
                return false;
            }
            return true;
        }
        return false;
    }

    private static boolean isPublicV4(byte[] bytes) {
        int a = bytes[0] & 0xff;
        int b = bytes[1] & 0xff;
        int c = bytes[2] & 0xff;
        return !(a == 0 || a == 10 || a == 127 || a >= 224
                || (a == 100 && b >= 64 && b <= 127)
                || (a == 169 && b == 254)
                || (a == 172 && b >= 16 && b <= 31)
                || (a == 192 && b == 168)
                || (a == 192 && b == 0 && (c == 0 || c == 2))
                || (a == 198 && (b == 18 || b == 19))
                || (a == 198 && b == 51 && c == 100)
                || (a == 203 && b == 0 && c == 113));
    }

    Optional<LinkPreview> parse(URI page, String html) {
        Map<String, String> meta = new HashMap<>();
        Matcher tags = META.matcher(html);
        while (tags.find()) {
            Map<String, String> attributes = new HashMap<>();
            Matcher attribute = ATTRIBUTE.matcher(tags.group());
            while (attribute.find()) {
                String value = attribute.group(3) != null ? attribute.group(3) : attribute.group(4);
                attributes.put(attribute.group(1).toLowerCase(Locale.ROOT), value);
            }
            String key = attributes.getOrDefault("property", attributes.get("name"));
            String content = attributes.get("content");
            if (key != null && content != null) {
                meta.putIfAbsent(key.toLowerCase(Locale.ROOT), content);
            }
        }
        String title = first(meta, "og:title", "twitter:title");
        if (title == null) {
            Matcher matcher = TITLE.matcher(html);
            title = matcher.find() ? matcher.group(1) : null;
        }
        String description = first(meta, "og:description", "twitter:description", "description");
        String image = first(meta, "og:image", "og:image:url", "twitter:image");
        title = clean(title, MAX_TITLE);
        description = clean(description, MAX_DESCRIPTION);
        String imageUrl = absoluteHttp(page, image == null ? null : unescape(image).trim());
        if (title == null && description == null && imageUrl == null) {
            return Optional.empty();
        }
        return Optional.of(new LinkPreview(page.toString(), title, description, imageUrl));
    }

    private String first(Map<String, String> meta, String... keys) {
        for (String key : keys) {
            String value = meta.get(key);
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String clean(String value, int max) {
        if (value == null) {
            return null;
        }
        String text = unescape(value).replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) {
            return null;
        }
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    private String absoluteHttp(URI page, String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            URI resolved = page.resolve(value);
            String scheme = resolved.getScheme() == null ? "" : resolved.getScheme().toLowerCase(Locale.ROOT);
            String text = resolved.toString();
            return (scheme.equals("http") || scheme.equals("https")) && text.length() <= MAX_URL ? text : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private String unescape(String value) {
        Matcher matcher = NUMERIC_ENTITY.matcher(value);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String replacement;
            try {
                int codePoint = Integer.parseInt(matcher.group(2), matcher.group(1).isEmpty() ? 10 : 16);
                replacement = new String(Character.toChars(codePoint));
            } catch (IllegalArgumentException e) {
                replacement = "";
            }
            matcher.appendReplacement(builder, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(builder);
        return builder.toString()
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&");
    }

    private record Cached(Optional<LinkPreview> preview, long expiresAt) {
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {

        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final List<byte[]> chunks = new ArrayList<>();
        private Flow.Subscription subscription;
        private int size;

        @Override
        public CompletionStage<byte[]> getBody() {
            return result;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                int take = Math.min(buffer.remaining(), MAX_BYTES - size);
                byte[] chunk = new byte[take];
                buffer.get(chunk);
                chunks.add(chunk);
                size += take;
            }
            if (size >= MAX_BYTES) {
                subscription.cancel();
                complete();
                return;
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable throwable) {
            if (size > 0) {
                complete();
            } else {
                result.completeExceptionally(throwable);
            }
        }

        @Override
        public void onComplete() {
            complete();
        }

        private void complete() {
            byte[] body = new byte[size];
            int offset = 0;
            for (byte[] chunk : chunks) {
                System.arraycopy(chunk, 0, body, offset, chunk.length);
                offset += chunk.length;
            }
            result.complete(body);
        }
    }
}
