package xyz.stark.uhc;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Fire-and-forget Discord embed announcements. */
final class Webhook {
    private final StarkUHC plugin;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    Webhook(StarkUHC plugin) {
        this.plugin = plugin;
    }

    void send(String title, String description, int color) {
        String url = plugin.getConfig().getString("discord-webhook", "");
        if (url == null || url.isBlank()) {
            return;
        }
        String body = "{\"allowed_mentions\":{\"parse\":[]},\"embeds\":[{\"title\":\"" + json(title)
                + "\",\"description\":\"" + json(description) + "\",\"color\":" + color + "}]}";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url.trim()))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
                // The URL is a secret, so it is never written to the log.
                if (error != null) {
                    plugin.getLogger().warning("Discord webhook failed: " + error.getClass().getSimpleName());
                } else if (response.statusCode() >= 300) {
                    plugin.getLogger().warning("Discord webhook returned HTTP " + response.statusCode());
                }
            });
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("discord-webhook is not a valid URL");
        }
    }

    private static String json(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                default -> {
                    if (c < 0x20) {
                        out.append(' ');
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
