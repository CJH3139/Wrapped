package com.wrapped.store;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class NameLookup {
    static final String URL = "https://api.crafty.gg/api/v2/players/";
    private static final Duration TIMEOUT = Duration.ofSeconds(8);

    private NameLookup() {
    }

    public static Optional<Set<String>> history(UUID uuid, String userAgent) {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(URL + uuid)).timeout(TIMEOUT)
                    .header("User-Agent", userAgent).header("Accept", "application/json").GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 404) {
                return Optional.of(Set.of());
            }
            if (response.statusCode() != 200) {
                return Optional.empty();
            }
            return Optional.of(NameStore.fromHistory(response.body(), uuid));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
