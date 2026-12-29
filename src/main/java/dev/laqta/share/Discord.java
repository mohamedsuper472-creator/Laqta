package dev.laqta.share;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Posts a file to one Discord channel through the channel's own webhook link. */
public final class Discord {
    private static final Pattern LINK = Pattern.compile("https://(?:ptb\\.|canary\\.)?discord(?:app)?\\.com/api/(?:v\\d+/)?webhooks/(\\d{5,25})/([\\w-]{20,200})");

    /** {@code key} names the text that explains the problem to the player. */
    public static final class ShareException extends IOException {
        public final String key;

        ShareException(String key) {
            super(key);
            this.key = key;
        }
    }

    private Discord() {}

    /** The clean form of a pasted channel link, or null if the text is something else. */
    public static String parseLink(String text) {
        Matcher matcher = LINK.matcher(text == null ? "" : text.strip());
        return matcher.matches() ? "https://discord.com/api/webhooks/" + matcher.group(1) + "/" + matcher.group(2) : null;
    }

    public static void send(String link, Path file) throws IOException { post(URI.create(link + "?wait=true"), file); }

    /** The link is a secret, so it never goes into an error message or the log. */
    static void post(URI address, Path file) throws IOException {
        String boundary = "laqta-" + UUID.randomUUID();
        String name = file.getFileName().toString().replaceAll("[\"\\\\\\p{Cntrl}]", "_");
        String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"payload_json\"\r\nContent-Type: application/json\r\n\r\n"
                + "{\"allowed_mentions\":{\"parse\":[]}}\r\n--" + boundary
                + "\r\nContent-Disposition: form-data; name=\"files[0]\"; filename=\"" + name + "\"\r\nContent-Type: video/mp4\r\n\r\n";
        try (HttpClient client = HttpClient.newBuilder().proxy(ProxySelector.getDefault()).connectTimeout(Duration.ofSeconds(20)).build()) {
            for (int attempt = 0; ; attempt++) {
                HttpRequest request = HttpRequest.newBuilder(address)
                        .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                        .header("User-Agent", "DiscordBot (laqta, 1)")
                        .timeout(Duration.ofMinutes(15))
                        .POST(BodyPublishers.concat(BodyPublishers.ofString(head), BodyPublishers.ofFile(file), BodyPublishers.ofString("\r\n--" + boundary + "--\r\n")))
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status / 100 == 2) return;
                if (status == 429 && attempt < 3) {
                    Thread.sleep(waitMillis(response.body()));
                    continue;
                }
                throw new ShareException(switch (status) {
                    case 401, 403, 404 -> "laqta.share.error.link";
                    case 413 -> "laqta.share.error.big";
                    default -> response.body().contains("40005") ? "laqta.share.error.big" : "laqta.share.error.discord";
                });
            }
        } catch (InterruptedException e) {
            throw new ShareException("laqta.share.error.internet");
        } catch (ShareException e) {
            throw e;
        } catch (IOException e) {
            throw new ShareException("laqta.share.error.internet");
        }
    }

    /** Discord asks for a pause when too much is sent at once and says how long. */
    private static long waitMillis(String body) {
        try {
            JsonObject json = JsonParser.parseString(body).getAsJsonObject();
            return Math.clamp((long) (json.get("retry_after").getAsDouble() * 1000) + 200, 500, 30_000);
        } catch (RuntimeException e) {
            return 3000;
        }
    }
}
