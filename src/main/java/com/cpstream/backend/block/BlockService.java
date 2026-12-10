package com.cpstream.backend.block;

import com.cpstream.backend.follow.Follow;
import com.cpstream.backend.follow.FollowRepository;
import com.cpstream.backend.user.User;
import com.cpstream.backend.user.UserRepository;
import com.cpstream.backend.user.UserResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Block/unblock operations. The viewer is always resolved from the
 * authenticated Clerk subject - never from a client-supplied id.
 */
@Service
@RequiredArgsConstructor
public class BlockService {

    private final BlockRepository blockRepository;
    private final UserRepository userRepository;
    private final FollowRepository followRepository;

    public String blockUser(String viewerExternalId, String targetUserId) {

        User viewer = resolveViewer(viewerExternalId);

        if (viewer.getId().equals(targetUserId)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "You cannot block yourself"
            );
        }

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Target user not found"
                ));

        removeFollowIfExists(viewer, target);
        removeFollowIfExists(target, viewer);

        if (blockRepository.existsByBlockerAndBlocked(viewer, target)) {
            return "Blocked successfully";
        }

        Block block = Block.builder()
                .blocker(viewer)
                .blocked(target)
                .build();

        blockRepository.save(block);

        return "Blocked successfully";
    }

    public String unblockUser(String viewerExternalId, String targetUserId) {

        User viewer = resolveViewer(viewerExternalId);

        User target = userRepository.findById(targetUserId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Target user not found"
                ));

        Block block = blockRepository.findByBlockerAndBlocked(viewer, target)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Block not found"
                ));

        blockRepository.delete(block);

        return "Unblocked successfully";
    }

    /**
     * Public endpoint helper: anonymous viewers are simply "not blocked".
     */
    public boolean isBlocked(String viewerExternalId, String targetUserId) {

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

        return blockRepository.existsByBlockerAndBlocked(viewer, target)
                || blockRepository.existsByBlockerAndBlocked(target, viewer);
    }

    public List<UserResponse> getBlockedUsers(String viewerExternalId) {

        User viewer = resolveViewer(viewerExternalId);

        return blockRepository.findByBlocker(viewer)
                .stream()
                .map(block -> mapToResponse(block.getBlocked()))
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

    private void removeFollowIfExists(User follower, User following) {
        Follow follow = followRepository.findByFollowerAndFollowing(follower, following)
                .orElse(null);

        if (follow != null) {
            followRepository.delete(follow);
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
