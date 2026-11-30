package com.edupulse.retrievalpost.config;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Builds the {@link RestClient}s of the two downstream services, each with its own base URL and
 * timeouts (the JDK client: a connect timeout and a timeout for the whole response).
 */
public final class HttpClients {

    private HttpClients() {
    }

    public static RestClient restClient(RestClient.Builder builder, String baseUrl, Duration connectTimeout,
                                        Duration readTimeout) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(readTimeout);
        return builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }
}
