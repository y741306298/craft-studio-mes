package com.mes.infra.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

@Configuration
public class RestTemplateConfig {

    @Bean
    @Primary
    public RestTemplate restTemplate() {
        return new RestTemplate();
    }

    @Bean
    public RestTemplate graphicsRestTemplate(
            @Value("${graphics.http.connect-timeout-ms:5000}") int connectMs,
            @Value("${graphics.http.read-timeout-ms:30000}") int readMs) {
        if (connectMs < 1 || readMs < 1) throw new IllegalArgumentException("图形 HTTP 超时必须为正数");
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectMs);
        factory.setReadTimeout(readMs);
        return new RestTemplate(factory);
    }
}
