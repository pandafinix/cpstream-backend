package com.cpstream.backend.user;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;

    /**
     * Syncs the Clerk identity into the local DB. The external id in the
     * body must match the authenticated JWT subject.
     */
    @PostMapping("/sync")
    public UserResponse syncUser(
            @RequestBody UserSyncRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return userService.syncUser(request, subject(jwt));
    }

    @PatchMapping("/{userId}/bio")
    public UserResponse updateBio(
            @PathVariable String userId,
            @RequestBody UserUpdateBioRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return userService.updateBio(userId, request, subject(jwt));
    }

    /**
     * Recommended users. Anonymous viewers (no JWT) get the unfiltered list;
     * signed-in viewers get one filtered by their follows/blocks.
     */
    @GetMapping("/recommended")
    public List<UserResponse> getRecommendedUsers(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return userService.getRecommendedUsers(subject(jwt));
    }

    @GetMapping("/search")
    public List<UserResponse> searchUsers(@RequestParam String term) {
        return userService.searchUsers(term);
    }

    @GetMapping("/{username}")
    public UserResponse getUserByUsername(@PathVariable String username) {
        return userService.getUserByUsername(username);
    }

    @PatchMapping("/{userId}/username")
    public UserResponse updateUsername(
            @PathVariable String userId,
            @RequestBody UserUpdateUsernameRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return userService.updateUsername(userId, request, subject(jwt));
    }

    private String subject(Jwt jwt) {
        return jwt == null ? null : jwt.getSubject();
    }
}
