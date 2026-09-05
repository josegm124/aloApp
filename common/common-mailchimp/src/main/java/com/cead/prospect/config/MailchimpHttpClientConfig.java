package com.cead.prospect.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Builds the Mailchimp-tuned {@link RestClient}.
 *
 * <p>{@code RestClient} rather than {@code WebClient}: this service is a blocking Spring MVC
 * service with strictly sequential outbound calls, and {@code RestClient} is the client Spring Boot
 * 3.5 recommends for exactly that shape. Both connect and read timeouts are always set, so a stalled
 * provider cannot hang a request thread indefinitely.
 */
@Configuration
public class MailchimpHttpClientConfig {

    /** Qualifier for the Mailchimp-tuned client. */
    public static final String MAILCHIMP_CLIENT = "mailchimpRestClient";

    @Bean(MAILCHIMP_CLIENT)
    public RestClient mailchimpRestClient(MailchimpProperties properties) {
        // No baseUrl here: the Mailchimp host embeds the account's data-centre prefix, which comes
        // from the Keychain at call time, not from configuration.
        return RestClient.builder()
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
