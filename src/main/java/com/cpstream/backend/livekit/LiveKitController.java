package com.cpstream.backend.livekit;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/livekit")
@RequiredArgsConstructor
public class LiveKitController {

    private final LiveKitService liveKitService;
    private final LiveKitWebhookVerifier webhookVerifier;
    private final ObjectMapper objectMapper;

    /**
     * Public. Viewers may join anonymously (random identity); signed-in
     * users join as themselves. canPublish=true requires owning the room.
     */
    @PostMapping("/token")
    public LiveKitTokenResponse createToken(
            @RequestBody LiveKitTokenRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return liveKitService.createToken(
                request,
                jwt == null ? null : jwt.getSubject()
        );
    }

    @PostMapping("/ingress")
    public LiveKitIngressResponse createIngress(
            @RequestBody LiveKitIngressRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) throws Exception {
        return liveKitService.createIngress(
                request,
                jwt.getSubject()
        );
    }

    /**
     * LiveKit posts webhook events here. The endpoint is public on
     * purpose - authenticity is enforced by verifying the JWT
     * signature and body checksum in LiveKitWebhookVerifier instead
     * of user auth.
     */
    @PostMapping("/webhook")
    public String handleWebhook(
            @RequestHeader(value = "Authorization", required = false)
            String authorization,
            @RequestBody String rawBody
    ) {
        webhookVerifier.verify(rawBody, authorization);

        LiveKitWebhookRequest request;

        try {
            request = objectMapper.readValue(
                    rawBody,
                    LiveKitWebhookRequest.class
            );
        } catch (Exception e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid LiveKit webhook payload"
            );
        }

        return liveKitService.handleWebhook(request);
    }

    @DeleteMapping("/ingress/{ingressId}")
    public String deleteIngress(
            @PathVariable String ingressId,
            @AuthenticationPrincipal Jwt jwt
    ) throws Exception {
        return liveKitService.deleteIngress(
                ingressId,
                jwt.getSubject()
        );
    }
}
