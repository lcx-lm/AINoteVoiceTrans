package com.classnote.app.model;

public class AckRequest {

    private final Long clientTime;

    public AckRequest(Long clientTime) {
        this.clientTime = clientTime;
    }

    public Long getClientTime() {
        return clientTime;
    }
}
