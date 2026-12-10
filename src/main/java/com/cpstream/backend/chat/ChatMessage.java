package com.cpstream.backend.chat;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "chat_messages")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String roomName;

    @Column(nullable = false)
    private String senderIdentity;

    @Column(nullable = false)
    private String senderName;

    /**
     * Internal id of the registered user who sent the message,
     * or null for anonymous viewers.
     */
    private String senderUserId;

    @Column(nullable = false)
    @Builder.Default
    private boolean anonymous = false;

    @Column(columnDefinition = "TEXT", nullable = false)
    private String message;

    private LocalDateTime createdAt;

    @PrePersist
    public void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
