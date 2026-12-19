package com.team.shop.agent;

public class AgentProtocolException extends RuntimeException {
    private final int status;
    private final AgentErrorResponse error;

    public AgentProtocolException(int status, AgentErrorResponse error) {
        super(error.message());
        this.status = status;
        this.error = error;
    }

    public int getStatus() { return status; }
    public AgentErrorResponse getError() { return error; }
}
