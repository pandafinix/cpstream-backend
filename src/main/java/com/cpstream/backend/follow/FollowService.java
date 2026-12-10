package com.cpstream.backend.follow;

import com.cpstream.backend.user.User;
import com.cpstream.backend.user.UserRepository;
import com.cpstream.backend.user.UserResponse;
import com.cpstream.backend.block.BlockRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Follow/unfollow operations. The viewer is always resolved from the
 * authenticated Clerk subject - never from a client-supplied id - so a
 * caller can only ever act as themselves.
 */
@Service
@RequiredArgsConstructor
public class FollowService {

    private final FollowRepository followRepository;
    private final UserRepository userRepository;
    private final BlockRepository blockRepository;

    public String followUser(String viewerExternalId, String targetUserId) {

        User viewer = resolveViewer(viewerExternalId);

        if (viewer.getId().equals(targetUserId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "You cannot follow yourself"
            );
        }

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Target user not found"
                ));

        if (isBlockedEitherWay(viewer, target)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Cannot follow this user"
            );
        }

        if (followRepository.existsByFollowerAndFollowing(viewer, target)) {
            return "Already following";
        }

        Follow follow = Follow.builder()
                .follower(viewer)
                .following(target)
                .build();

        followRepository.save(follow);

        return "Followed successfully";
    }

    public String unfollowUser(String viewerExternalId, String targetUserId) {

        User viewer = resolveViewer(viewerExternalId);

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Target user not found"
                ));

        Follow follow = followRepository.findByFollowerAndFollowing(viewer, target)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Follow not found"
                ));

        followRepository.delete(follow);

        return "Unfollowed successfully";
    }

    public long getFollowerCount(String targetUserId) {

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Target user not found"
                ));

        return followRepository.countByFollowing(target);
    }

    /**
     * Public endpoint helper: anonymous viewers are simply "not following".
     */
    public boolean isFollowing(String viewerExternalId, String targetUserId) {

        if (viewerExternalId == null || viewerExternalId.isBlank()) {
            return false;
        }

        User viewer = userRepository.findByExternalUserId(viewerExternalId)
                .orElse(null);

        if (viewer == null) {
            return false;
        }

        User target = userRepository.findById(targetUserId)
                .orElse(null);

        if (target == null) {
            return false;
        }

        if (isBlockedEitherWay(viewer, target)) {
            return false;
        }

        return followRepository.existsByFollowerAndFollowing(viewer, target);
    }

    public List<UserResponse> getFollowingUsers(String viewerExternalId) {

        User viewer = resolveViewer(viewerExternalId);

        return followRepository.findByFollower(viewer)
                .stream()
                .map(Follow::getFollowing)
                .filter(user -> !isBlockedEitherWay(viewer, user))
                .map(this::mapToResponse)
                .toList();
    }

    private User resolveViewer(String externalUserId) {

        if (externalUserId == null || externalUserId.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "You must be signed in"
            );
        }

        return userRepository.findByExternalUserId(externalUserId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Your user profile does not exist yet - call /api/users/sync first"
                ));
    }

    private boolean isBlockedEitherWay(User viewer, User target) {
        return blockRepository.existsByBlockerAndBlocked(viewer, target)
                || blockRepository.existsByBlockerAndBlocked(target, viewer);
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
