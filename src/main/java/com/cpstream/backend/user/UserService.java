package com.cpstream.backend.user;

import com.cpstream.backend.stream.Stream;
import com.cpstream.backend.stream.StreamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import com.cpstream.backend.block.Block;
import com.cpstream.backend.block.BlockRepository;
import com.cpstream.backend.follow.Follow;
import com.cpstream.backend.follow.FollowRepository;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final StreamRepository streamRepository;
    private final FollowRepository followRepository;
    private final BlockRepository blockRepository;

    /**
     * Syncs the Clerk identity into the local database. The external id in
     * the request must match the authenticated JWT subject, so nobody can
     * create or hijack another user's row.
     */
    public UserResponse syncUser(
            UserSyncRequest request,
            String authenticatedExternalId
    ) {

        if (authenticatedExternalId == null
                || authenticatedExternalId.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "You must be signed in to sync a user"
            );
        }

        if (request.getExternalUserId() == null
                || request.getExternalUserId().isBlank()) {
            throw new RuntimeException("External user id is required");
        }

        if (!authenticatedExternalId.equals(
                request.getExternalUserId().trim()
        )) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You can only sync your own profile"
            );
        }

        if (request.getUsername() == null || request.getUsername().isBlank()) {
            throw new RuntimeException("Username is required");
        }

        User user = userRepository.findByExternalUserId(request.getExternalUserId())
                .orElse(null);

        if (user == null) {
            /*
             * Never adopt an existing row just because the username matches -
             * that would let anyone take over another user's account by
             * signing up with their username.
             */
            if (userRepository.existsByUsername(request.getUsername().trim())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Username already taken"
                );
            }

            user = User.builder()
                    .externalUserId(request.getExternalUserId())
                    .username(request.getUsername())
                    .imageUrl(request.getImageUrl())
                    .bio(request.getBio())
                    .build();

            user = userRepository.save(user);

            Stream stream = Stream.builder()
                    .name(request.getUsername() + "'s stream")
                    .user(user)
                    .build();

            streamRepository.save(stream);
        } else {
            user.setExternalUserId(request.getExternalUserId());
            user.setImageUrl(request.getImageUrl());

            if (request.getBio() != null) {
                user.setBio(request.getBio());
            }

            user = userRepository.save(user);
        }

        return mapToResponse(user);
    }

    public UserResponse getUserByUsername(String username) {

        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new RuntimeException("User not found"));

        return mapToResponse(user);
    }

    /**
     * Recommended users for the signed-in viewer. When {@code viewerExternalId}
     * is null/blank (anonymous) the full list is returned.
     */
    public List<UserResponse> getRecommendedUsers(String viewerExternalId) {

        List<User> users = userRepository.findAll();

        if (viewerExternalId == null || viewerExternalId.isBlank()) {
            return users.stream()
                    .map(this::mapToResponse)
                    .toList();
        }

        User viewer = userRepository.findByExternalUserId(viewerExternalId)
                .orElse(null);

        if (viewer == null) {
            return users.stream()
                    .map(this::mapToResponse)
                    .toList();
        }

        Set<String> remove = new HashSet<>();

        remove.add(viewer.getId());

        List<Follow> following = followRepository.findByFollower(viewer);
        for (Follow it : following) {
            remove.add(it.getFollowing().getId());
        }

        List<Block> blockedByMe = blockRepository.findByBlocker(viewer);
        for (Block it : blockedByMe) {
            remove.add(it.getBlocked().getId());
        }

        List<Block> blockedMe = blockRepository.findByBlocked(viewer);
        for (Block it : blockedMe) {
            remove.add(it.getBlocker().getId());
        }

        return users.stream()
                .filter(user -> !remove.contains(user.getId()))
                .map(this::mapToResponse)
                .toList();
    }
public UserResponse updateUsername(
        String userId,
        UserUpdateUsernameRequest request,
        String externalUserId
) {

    if (request.getUsername() == null || request.getUsername().isBlank()) {
        throw new RuntimeException("Username is required");
    }

    String newUsername = request.getUsername().trim();

    if (!newUsername.matches("^[a-zA-Z0-9_]{3,30}$")) {
        throw new RuntimeException("Username can only contain letters, numbers, and underscores");
    }

    User user = userRepository.findById(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));

    assertOwned(user, externalUserId);

    if (!user.getUsername().equals(newUsername)
            && userRepository.existsByUsername(newUsername)) {
        throw new RuntimeException("Username already taken");
    }

    String oldUsername = user.getUsername();

    user.setUsername(newUsername);
    user = userRepository.save(user);

    Stream stream = streamRepository.findByUserUsername(newUsername).orElse(null);

    if (stream != null
            && stream.getName() != null
            && stream.getName().equals(oldUsername + "'s stream")) {
        stream.setName(newUsername + "'s stream");
        streamRepository.save(stream);
    }

    return mapToResponse(user);
}
public UserResponse updateBio(
        String userId,
        UserUpdateBioRequest request,
        String externalUserId
) {

    User user = userRepository.findById(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));

    assertOwned(user, externalUserId);

    String bio = request.getBio();

    if (bio != null) {
        bio = bio.trim();
    }

    if (bio != null && bio.length() > 500) {
        throw new RuntimeException("Bio must be at most 500 characters");
    }

    user.setBio(bio == null ? "" : bio);

    user = userRepository.save(user);

    return mapToResponse(user);
}
public List<UserResponse> searchUsers(String term) {

    if (term == null || term.isBlank()) {
        return List.of();
    }

    return userRepository.findByUsernameContainingIgnoreCase(term.trim())
            .stream()
            .map(this::mapToResponse)
            .toList();
}
    private void assertOwned(User user, String externalUserId) {

        if (externalUserId == null || externalUserId.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "You must be signed in"
            );
        }

        if (!externalUserId.equals(user.getExternalUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You can only edit your own profile"
            );
        }
    }

    private UserResponse mapToResponse(User user) {
        return UserResponse.builder()
                .id(user.getId())
                .externalUserId(user.getExternalUserId())
                .username(user.getUsername())
                .imageUrl(user.getImageUrl())
                .bio(user.getBio())
                .build();
    }
}