package me.mrvoidx.onlyflags.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;

public final class MineSkinClient {
    public static final String DEFAULT_BASE = "https://api.mineskin.org";

    private static final long POLL_INTERVAL_MS = 2_000;
    private static final long JOB_TIMEOUT_MS = 90_000;
    private static final Pattern HASH = Pattern.compile("[0-9a-fA-F]{32,64}");

    public record Result(String hash, long retryAfterMs, String error) {
        static Result ok(String hash) {
            return new Result(hash, 0, null);
        }

        static Result limited(long ms) {
            return new Result(null, Math.max(ms, 1), null);
        }

        static Result failed(String error) {
            return new Result(null, 0, error);
        }
    }

    private final HttpClient http;
    private final String apiKey;
    private final String base;

    public MineSkinClient(HttpClient http, String apiKey, String base) {
        this.http = http;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.base = base;
    }

    public Result generate(byte[] png, String name) {
        try {
            String boundary = "OnlyFlags" + UUID.randomUUID().toString().replace("-", "");
            HttpRequest request = request("/v2/queue")
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(multipart(boundary, png, name)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            JsonObject root = parse(response.body());

            int status = response.statusCode();
            if (status == 429) {
                return Result.limited(retryAfterMs(response, root));
            }
            if (status == 200 || status == 202) {
                String hash = hashFrom(root);
                if (hash != null) {
                    return Result.ok(hash);
                }
                String jobId = jobId(root);
                if (jobId == null) {
                    return Result.failed("MineSkin response had no job id");
                }
                return poll(jobId);
            }
            return Result.failed("MineSkin HTTP " + status + ": " + errorMessage(root, response.body()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.failed("interrupted");
        } catch (Exception e) {
            return Result.failed(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private Result poll(String jobId) throws IOException, InterruptedException {
        long deadline = System.currentTimeMillis() + JOB_TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_INTERVAL_MS);

            HttpResponse<String> response = http.send(request("/v2/queue/" + jobId).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            JsonObject root = parse(response.body());

            if (response.statusCode() == 429) {
                Thread.sleep(Math.min(retryAfterMs(response, root), 30_000));
                continue;
            }
            if (response.statusCode() != 200) {
                return Result.failed("MineSkin HTTP " + response.statusCode() + " while polling: "
                        + errorMessage(root, response.body()));
            }

            JsonObject job = obj(root, "job");
            String state = job != null && job.has("status") && job.get("status").isJsonPrimitive()
                    ? job.get("status").getAsString() : "";
            if (state.equalsIgnoreCase("failed")) {
                return Result.failed("MineSkin job failed: " + errorMessage(root, response.body()));
            }

            String hash = hashFrom(root);
            if (hash != null) {
                return Result.ok(hash);
            }
            if (state.equalsIgnoreCase("completed")) {
                String skinUuid = job.has("result") && job.get("result").isJsonPrimitive()
                        ? job.get("result").getAsString() : null;
                if (skinUuid == null) {
                    return Result.failed("job completed without a skin");
                }
                HttpResponse<String> skinResponse = http.send(request("/v2/skins/" + skinUuid).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                String fetched = hashFrom(parse(skinResponse.body()));
                return fetched != null ? Result.ok(fetched) : Result.failed("could not read the generated skin");
            }
        }
        return Result.failed("timed out waiting for MineSkin");
    }

    private HttpRequest.Builder request(String path) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", Http.USER_AGENT)
                .header("Accept", "application/json");
        if (!apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        return builder;
    }

    private static byte[] multipart(String boundary, byte[] png, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(png.length + 512);
        field(out, boundary, "variant", "classic");
        field(out, boundary, "name", name);
        field(out, boundary, "visibility", "unlisted");
        out.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"flag.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(png);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static void field(ByteArrayOutputStream out, String boundary, String name, String value) throws IOException {
        out.write(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
                + value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }

    private static String hashFrom(JsonObject root) {
        JsonObject texture = obj(obj(root, "skin"), "texture");
        if (texture == null) {
            return null;
        }
        JsonObject url = obj(texture, "url");
        if (url != null && url.has("skin") && url.get("skin").isJsonPrimitive()) {
            String hash = hashFromUrl(url.get("skin").getAsString());
            if (hash != null) {
                return hash;
            }
        }
        JsonObject data = obj(texture, "data");
        if (data != null && data.has("value") && data.get("value").isJsonPrimitive()) {
            try {
                String json = new String(Base64.getDecoder().decode(data.get("value").getAsString()),
                        StandardCharsets.UTF_8);
                JsonObject skin = obj(obj(JsonParser.parseString(json).getAsJsonObject(), "textures"), "SKIN");
                if (skin != null && skin.has("url")) {
                    return hashFromUrl(skin.get("url").getAsString());
                }
            } catch (RuntimeException ignored) {
            }
        }
        return null;
    }

    private static String hashFromUrl(String url) {
        String hash = url.substring(url.lastIndexOf('/') + 1);
        return HASH.matcher(hash).matches() ? hash : null;
    }

    private static String jobId(JsonObject root) {
        JsonObject job = obj(root, "job");
        JsonObject holder = job != null ? job : root;
        return holder.has("id") && holder.get("id").isJsonPrimitive() ? holder.get("id").getAsString() : null;
    }

    private static long retryAfterMs(HttpResponse<?> response, JsonObject root) {
        long ms = 0;
        String header = response.headers().firstValue("Retry-After").orElse(null);
        if (header != null) {
            try {
                ms = (long) (Double.parseDouble(header.trim()) * 1000);
            } catch (NumberFormatException ignored) {
            }
        }
        if (ms <= 0) {
            JsonObject next = obj(obj(root, "rateLimit"), "next");
            if (next != null && next.has("relative") && next.get("relative").isJsonPrimitive()) {
                try {
                    ms = next.get("relative").getAsLong();
                } catch (RuntimeException ignored) {
                }
            }
        }
        if (ms <= 0) {
            ms = 60_000;
        }
        return Math.min(Math.max(ms, 1_000), 600_000);
    }

    private static String errorMessage(JsonObject root, String rawBody) {
        JsonElement error = root.get("error");
        if (error != null && error.isJsonPrimitive()) {
            return error.getAsString();
        }
        JsonElement errors = root.get("errors");
        if (errors != null && errors.isJsonArray()) {
            JsonArray array = errors.getAsJsonArray();
            if (!array.isEmpty()) {
                JsonElement first = array.get(0);
                if (first.isJsonObject() && first.getAsJsonObject().has("message")) {
                    return first.getAsJsonObject().get("message").getAsString();
                }
                return first.toString();
            }
        }
        String body = rawBody == null ? "" : rawBody.strip();
        return body.length() > 200 ? body.substring(0, 200) : body;
    }

    private static JsonObject obj(JsonObject parent, String key) {
        if (parent == null) {
            return null;
        }
        JsonElement element = parent.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static JsonObject parse(String body) {
        try {
            JsonElement element = JsonParser.parseString(body == null ? "" : body);
            return element.isJsonObject() ? element.getAsJsonObject() : new JsonObject();
        } catch (JsonParseException e) {
            return new JsonObject();
        }
    }
}
