package com.classnote.aiclassnoteasr.config;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AudioConfig {

    @Bean
    public MultipartConfigElement multipartConfigElement(
            @Value("${app.audio.max-part-bytes:52428800}") long maxPartBytes
    ) {
        long maxRequestBytes = maxPartBytes + 2L * 1024 * 1024;
        return new MultipartConfigElement("", maxPartBytes, maxRequestBytes, 0);
    }
}