package com.cead.prospect.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Builds the Lusha-tuned {@link RestClient}.
 *
 * <p>{@code RestClient} rather than {@code WebClient}: this leaves retry and backoff as explicit,
 * testable code in {@code RetryExecutor} rather than a Reactor operator, which is what lets a
 * credit-consuming Lusha call be marked "never retry" in a way a reviewer can see.
 */
@Configuration
public class LushaHttpClientConfig {

    /** Qualifier for the Lusha-tuned client. */
    public static final String LUSHA_CLIENT = "lushaRestClient";

    @Bean(LUSHA_CLIENT)
    public RestClient lushaRestClient(LushaProperties properties) {
        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(
                        requestFactory(properties.connectTimeout(), properties.readTimeout()))
                .build();
    }

    private ClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        HttpClient httpClient =
                HttpClient.newBuilder()
                        .connectTimeout(connectTimeout)
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
