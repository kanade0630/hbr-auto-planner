package com.hbr.planner.pipeline.fetch;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** 基于 JDK 原生 HttpClient 的主数据传输实现。 */
public final class JdkHttpTransport implements MasterHttpTransport {

    private final HttpClient client;
    private final Duration timeout;
    private final int maxAttempts;

    public JdkHttpTransport(Duration timeout, int maxAttempts) {
        this.timeout = timeout;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.client = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public HttpResult get(URI uri) throws IOException, InterruptedException {
        IOException lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(timeout)
                        .GET()
                        .build();
                HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
                if (response.statusCode() < 500 || attempt == maxAttempts) {
                    return new HttpResult(response.statusCode(), response.body());
                }
            } catch (IOException error) {
                lastError = error;
                if (attempt == maxAttempts) {
                    throw error;
                }
            }
        }
        throw lastError == null ? new IOException("HTTP 拉取失败: " + uri) : lastError;
    }
}
