package com.classnote.aiclassnoteasr.config;

import com.classnote.aiclassnoteasr.websocket.LiveTranscribeWebSocketHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final LiveTranscribeWebSocketHandler handler;
    private final LiveHandshakeInterceptor interceptor;

    public WebSocketConfig(LiveTranscribeWebSocketHandler handler, LiveHandshakeInterceptor interceptor) {
        this.handler = handler;
        this.interceptor = interceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/live-transcribe")
                .addInterceptors(interceptor)
                .setAllowedOriginPatterns("*");
    }
}
