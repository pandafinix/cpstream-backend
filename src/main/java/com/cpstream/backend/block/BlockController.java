package com.cpstream.backend.block;

import com.cpstream.backend.user.UserResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/blocks")
@RequiredArgsConstructor
public class BlockController {

    private final BlockService blockService;

    /** Signed-in viewer's blocked list. */
    @GetMapping
    public List<UserResponse> getBlockedUsers(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return blockService.getBlockedUsers(subject(jwt));
    }

    @PostMapping("/{targetUserId}")
    public String blockUser(
            @PathVariable String targetUserId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return blockService.blockUser(subject(jwt), targetUserId);
    }

    @DeleteMapping("/{targetUserId}")
    public String unblockUser(
            @PathVariable String targetUserId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return blockService.unblockUser(subject(jwt), targetUserId);
    }

    /**
     * Block state between the current viewer and a target.
     * Anonymous viewers (no JWT) simply get false.
     */
    @GetMapping("/{targetUserId}/status")
    public boolean isBlocked(
            @PathVariable String targetUserId,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return blockService.isBlocked(subject(jwt), targetUserId);
    }

    private String subject(Jwt jwt) {
        return jwt == null ? null : jwt.getSubject();
    }
}
