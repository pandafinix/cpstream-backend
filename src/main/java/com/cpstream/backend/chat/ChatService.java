package com.cpstream.backend.chat;

import com.cpstream.backend.follow.FollowRepository;
import com.cpstream.backend.stream.Stream;
import com.cpstream.backend.stream.StreamRepository;
import com.cpstream.backend.user.User;
import com.cpstream.backend.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class ChatService {

    public static final String ANONYMOUS_PREFIX = "anon-";

    private static final int MAX_SENDER_NAME_LENGTH = 60;
    private static final int MAX_IDENTITY_LENGTH = 120;

    /**
     * Server-side delay applied to message visibility when a stream has
     * "delayed chat" enabled. Messages younger than this are hidden from
     * readers, giving moderators a window to react.
     */
    private static final long CHAT_DELAY_SECONDS = 15;

    private final ChatMessageRepository chatMessageRepository;
    private final StringRedisTemplate redisTemplate;
    private final UserRepository userRepository;
    private final StreamRepository streamRepository;
    private final FollowRepository followRepository;

    @Value("${chat.rate-limit.window-seconds:10}")
    private long windowSeconds;

    @Value("${chat.rate-limit.max-messages:5}")
    private long maxMessages;

    private SecureRandom secureRandom = new SecureRandom();

    public ChatMessageResponse saveMessage(ChatMessageRequest request) {

        if (request.getRoomName() == null || request.getRoomName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room name is required");
        }

        if (request.getSenderIdentity() == null || request.getSenderIdentity().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sender identity is required");
        }

        if (request.getSenderName() == null || request.getSenderName().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sender name is required");
        }

        if (request.getMessage() == null || request.getMessage().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message is required");
        }

        String roomName = request.getRoomName().trim();
        String identity = request.getSenderIdentity().trim();
        String senderName = request.getSenderName().trim();

        if (roomName.length() > MAX_IDENTITY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room name is too long");
        }

        if (identity.length() > MAX_IDENTITY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sender identity is too long");
        }

        if (senderName.length() > MAX_SENDER_NAME_LENGTH) {
            senderName = senderName.substring(0, MAX_SENDER_NAME_LENGTH);
        }

        String cleanedMessage = request.getMessage().trim();

        if (cleanedMessage.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message is too long");
        }

        /*
         * Room names are the streamer's username - chat only exists
         * for a real stream. Enforce its chat settings server-side.
         */
        Stream stream = streamRepository
                .findByUserUsername(roomName)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Stream not found"
                ));

        if (!stream.isChatEnabled()) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Chat is disabled for this stream"
            );
        }

        boolean anonymous = identity.startsWith(ANONYMOUS_PREFIX);

        if (stream.isChatFollowersOnly()) {
            boolean allowed = false;

            if (!anonymous) {
                User viewer = userRepository
                        .findByExternalUserId(identity)
                        .orElse(null);

                if (viewer != null) {
                    allowed = followRepository
                            .existsByFollowerAndFollowing(
                                    viewer,
                                    stream.getUser()
                            );
                }
            }

            if (!allowed) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Only followers of this streamer can chat"
                );
            }
        }

        checkRateLimit(roomName, identity);

        ChatMessage chatMessage = ChatMessage.builder()
                .roomName(roomName)
                .senderIdentity(identity)
                .senderName(senderName)
                .message(cleanedMessage)
                .build();

        if (anonymous) {
            chatMessage.setSenderUserId(null);
            chatMessage.setAnonymous(true);
        } else {
            Optional<User> sender = userRepository.findByExternalUserId(identity);

            if (sender.isPresent()) {
                chatMessage.setSenderUserId(sender.get().getId());
                chatMessage.setAnonymous(false);
            } else {
                /*
                 * Identity looks like a registered-user id but no such
                 * user exists. Treat the message as anonymous rather
                 * than rejecting it, but never grant profile access.
                 */
                chatMessage.setSenderUserId(null);
                chatMessage.setAnonymous(true);
            }
        }

        ChatMessage saved = chatMessageRepository.save(chatMessage);

        return mapToResponse(saved);
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getMessages(String roomName) {

        if (roomName == null || roomName.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Room name is required");
        }

        Stream stream = streamRepository
                .findByUserUsername(roomName.trim())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Stream not found"
                ));

        List<ChatMessage> messages =
                chatMessageRepository.findTop50ByRoomNameOrderByCreatedAtDesc(roomName.trim());

        Collections.reverse(messages);

        if (stream.isChatDelayed()) {
            /*
             * Server-side delay: hide messages younger than the delay
             * window so readers always lag behind real time.
             */
            java.time.LocalDateTime cutoff =
                    java.time.LocalDateTime.now().minusSeconds(CHAT_DELAY_SECONDS);

            messages = messages.stream()
                    .filter(message ->
                            message.getCreatedAt() != null
                                    && !message.getCreatedAt().isAfter(cutoff))
                    .toList();
        }

        return mapToResponses(messages);
    }

    /**
     * Issues a random identity for anonymous (not signed-in) viewers.
     * The frontend stores it in sessionStorage and sends it as
     * senderIdentity with each chat message.
     */
    public AnonymousIdentityResponse createAnonymousIdentity() {
        int suffix = 1000 + secureRandom.nextInt(9000);
        byte[] bytes = new byte[5];
        secureRandom.nextBytes(bytes);

        StringBuilder token = new StringBuilder();
        for (byte b : bytes) {
            token.append(String.format("%02x", b & 0xff));
        }

        return AnonymousIdentityResponse.builder()
                .identity(ANONYMOUS_PREFIX + token)
                .name("Anonymous " + suffix)
                .build();
    }

    private void checkRateLimit(String roomName, String senderIdentity) {
        String key = "chat:rate:" + roomName + ":" + senderIdentity;

        Long count = redisTemplate.opsForValue().increment(key);

        if (count != null && count == 1) {
            redisTemplate.expire(key, Duration.ofSeconds(windowSeconds));
        }

        if (count != null && count > maxMessages) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "You are sending messages too fast"
            );
        }
    }

    private List<ChatMessageResponse> mapToResponses(List<ChatMessage> messages) {

        List<String> userIds = messages.stream()
                .map(ChatMessage::getSenderUserId)
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .toList();

        java.util.Map<String, User> usersById = userIds.isEmpty()
                ? java.util.Map.of()
                : userRepository.findAllById(userIds)
                        .stream()
                        .collect(java.util.stream.Collectors.toMap(
                                User::getId,
                                user -> user,
                                (a, b) -> a
                        ));

        return messages.stream()
                .map(message -> mapToResponse(message, usersById))
                .toList();
    }

    private ChatMessageResponse mapToResponse(ChatMessage chatMessage) {
        return mapToResponse(chatMessage, null);
    }

    private ChatMessageResponse mapToResponse(
            ChatMessage chatMessage,
            java.util.Map<String, User> preloadedUsers
    ) {
        String username = null;
        String profileUrl = null;

        String senderUserId = chatMessage.getSenderUserId();

        if (senderUserId != null && !senderUserId.isBlank()) {
            User sender = null;

            if (preloadedUsers != null) {
                sender = preloadedUsers.get(senderUserId);
            } else if (userRepository != null) {
                sender = userRepository.findById(senderUserId).orElse(null);
            }

            if (sender != null) {
                username = sender.getUsername();
                profileUrl = "/profile/" + username;
            }
        }

        String identity = chatMessage.getSenderIdentity();
        String shortId = identity == null
                ? ""
                : identity.substring(Math.max(0, identity.length() - 8));

        return ChatMessageResponse.builder()
                .id(chatMessage.getId())
                .roomName(chatMessage.getRoomName())
                .senderIdentity(identity)
                .senderShortId(shortId)
                .senderName(chatMessage.getSenderName())
                .senderUserId(chatMessage.getSenderUserId())
                .senderUsername(username)
                .senderProfileUrl(profileUrl)
                .anonymous(chatMessage.isAnonymous())
                .message(chatMessage.getMessage())
                .createdAt(chatMessage.getCreatedAt())
                .build();
    }
}
