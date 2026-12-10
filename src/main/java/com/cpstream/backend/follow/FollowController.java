package com.cpstream.backend.follow;

import com.cpstream.backend.user.UserResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/follows")
@RequiredArgsConstructor
public class FollowController {

    private final FollowService followService;

    /** Signed-in viewer's following list. */
    @GetMapping
    public List<UserResponse> getFollowingUsers(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return followService.getFollowingUsers(subject(jwt));
    }

    @PostMapping("/{targetUserId}")
    public String followUser(
            @PathVariable String targetUserId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return followService.followUser(subject(jwt), targetUserId);
    }

    @DeleteMapping("/{targetUserId}")
    public String unfollowUser(
            @PathVariable String targetUserId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return followService.unfollowUser(subject(jwt), targetUserId);
    }

    /** Public follower count for a profile. */
    @GetMapping("/{targetUserId}/count")
    public long getFollowerCount(@PathVariable String targetUserId) {
        return followService.getFollowerCount(targetUserId);
    }

    /**
     * Follow state of the current viewer against a target.
     * Anonymous viewers (no JWT) simply get false.
     */
    @GetMapping("/{targetUserId}/status")
    public boolean isFollowing(
            @PathVariable String targetUserId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return followService.isFollowing(subject(jwt), targetUserId);
    }

    private String subject(Jwt jwt) {
        return jwt == null ? null : jwt.getSubject();
    }
}
