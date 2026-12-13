package me.mrvoidx.onlyflags.net;

import java.net.http.HttpClient;
import java.time.Duration;

public final class Http {

    public static final String USER_AGENT = "OnlyFlags (Minecraft plugin by MrVoidx)";

    private Http() {
    }

    public static HttpClient client() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }
}
