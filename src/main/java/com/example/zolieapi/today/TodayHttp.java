package com.example.zolieapi.today;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class TodayHttp {

    public static final String USER_AGENT = "ZolieAPI/1.0 https://zolie.ditarector.tech";

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    public record Result(int status, String body, Map<String, String> headers) {

        public String header(String name) {
            return headers.get(name.toLowerCase());
        }
    }

    public Result get(String url, Map<String, String> headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).GET()
                .header("User-Agent", USER_AGENT);
        headers.forEach(request::header);
        HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        Map<String, String> lower = new java.util.HashMap<>();
        response.headers().map().forEach((name, values) -> lower.put(name.toLowerCase(), values.get(0)));
        return new Result(response.statusCode(), response.body(), lower);
    }
}
