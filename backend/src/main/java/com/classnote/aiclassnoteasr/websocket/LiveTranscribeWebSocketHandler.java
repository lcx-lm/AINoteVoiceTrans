package com.classnote.aiclassnoteasr.websocket;

import com.classnote.aiclassnoteasr.service.LiveStreamService;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.nio.ByteBuffer;

@Component
public class LiveTranscribeWebSocketHandler extends AbstractWebSocketHandler {

    private final LiveStreamService liveStreamService;

    public LiveTranscribeWebSocketHandler(LiveStreamService liveStreamService) {
        this.liveStreamService = liveStreamService;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Boolean translate = (Boolean) session.getAttributes().get("translate");
        String translateMode = (String) session.getAttributes().get("translateMode");
        String userId = (String) session.getAttributes().get("userId");
        liveStreamService.open(session, userId, Boolean.TRUE.equals(translate), translateMode);
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        ByteBuffer buffer = message.getPayload();
        byte[] pcm = new byte[buffer.remaining()];
        buffer.get(pcm);
        liveStreamService.appendAudio(session.getId(), pcm);
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        liveStreamService.handleControl(session.getId(), message.getPayload());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        liveStreamService.close(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        liveStreamService.close(session.getId());
    }
}
