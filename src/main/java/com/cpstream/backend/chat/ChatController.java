package com.cpstream.backend.chat;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    @PostMapping("/messages")
    public ChatMessageResponse saveMessage(@RequestBody ChatMessageRequest request) {
        return chatService.saveMessage(request);
    }

    @GetMapping("/messages/{roomName}")
    public List<ChatMessageResponse> getMessages(@PathVariable String roomName) {
        return chatService.getMessages(roomName);
    }

    /**
     * Returns a random, throwaway identity for anonymous viewers.
     * The frontend stores it in sessionStorage and sends it back as
     * senderIdentity so all messages from the same anonymous viewer
     * in a session share one random id.
     */
    @PostMapping("/anonymous-identity")
    public AnonymousIdentityResponse createAnonymousIdentity() {
        return chatService.createAnonymousIdentity();
    }
}
