package com.cpstream.backend.chat;

import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class ChatMessageResponse {

    private String id;

    private String roomName;

    private String senderIdentity;

    /**
     * Short, display-safe version of the sender identity
     * (last 8 chars). Safe to render in the chat UI.
     */
    private String senderShortId;

    private String senderName;

    /**
     * Internal id of the registered user, or null for
     * anonymous viewers.
     */
    private String senderUserId;

    /**
     * Username of the registered sender, or null for
     * anonymous viewers.
     */
    private String senderUsername;

    /**
     * Frontend route of the sender's profile
     * (e.g. "/profile/someuser"), or null for anonymous
     * viewers who have no profile to visit.
     */
    private String senderProfileUrl;

    private boolean anonymous;

    private String message;

    private LocalDateTime createdAt;
}
