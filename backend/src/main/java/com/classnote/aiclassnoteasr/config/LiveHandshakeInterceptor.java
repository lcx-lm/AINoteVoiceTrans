package com.classnote.aiclassnoteasr.config;

import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.mapper.UserMapper;
import com.classnote.aiclassnoteasr.service.JwtService;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

@Component
public class LiveHandshakeInterceptor implements HandshakeInterceptor {

    private final JwtService jwtService;
    private final UserMapper userMapper;

    public LiveHandshakeInterceptor(JwtService jwtService, UserMapper userMapper) {
        this.jwtService = jwtService;
        this.userMapper = userMapper;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        URI uri = request.getURI();
        String token = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("token");
        if (token == null || token.isBlank()) {
            return false;
        }
        String userId = jwtService.parseUserId(token.trim());
        if (userId == null) {
            return false;
        }
        User user = userMapper.findById(userId);
        if (user == null || Boolean.TRUE.equals(user.getDisabled())) {
            return false;
        }
        String translate = UriComponentsBuilder.fromUri(uri).build()
                .getQueryParams().getFirst("translate");
        String translateMode = UriComponentsBuilder.fromUri(uri).build()
                .getQueryParams().getFirst("translate_mode");
        attributes.put("userId", userId);
        attributes.put("translate", "true".equalsIgnoreCase(translate));
        attributes.put("translateMode", translateMode == null ? "" : translateMode.trim());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
    }
}
