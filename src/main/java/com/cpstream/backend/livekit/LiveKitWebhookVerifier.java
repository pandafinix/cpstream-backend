package com.cpstream.backend.livekit;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;

/**
 * Verifies LiveKit webhook authenticity the same way the official
 * LiveKit server SDKs do:
 *
 * <ul>
 *   <li>The Authorization header carries a JWT signed with the
 *       LiveKit API secret (HMAC-SHA256), issued by the API key,
 *       with a 60 second clock leeway.</li>
 *   <li>The JWT must contain a {@code sha256} claim equal to the
 *       base64-encoded SHA-256 digest of the raw request body.</li>
 * </ul>
 *
 * Verification is on by default (livekit.webhook-verify=true) so that
 * the public /api/livekit/webhook endpoint cannot be abused to flip
 * arbitrary streams live/offline. Set it to false only for local
 * debugging.
 */
@Component
public class LiveKitWebhookVerifier {

    @Value("${livekit.api-key}")
    private String apiKey;

    @Value("${livekit.api-secret}")
    private String apiSecret;

    @Value("${livekit.webhook-verify:true}")
    private boolean webhookVerify;

    public void verify(String rawBody, String authorizationHeader) {

        if (!webhookVerify) {
            return;
        }

        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Missing LiveKit webhook authorization header"
            );
        }

        String token = authorizationHeader.trim();

        if (token.regionMatches(true, 0, "Bearer ", 0, 7)) {
            token = token.substring(7).trim();
        }

        SecretKey key = Keys.hmacShaKeyFor(
                apiSecret.getBytes(StandardCharsets.UTF_8)
        );

        Map<String, Object> claims;

        try {
            claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(apiKey)
                    .allowedClockSkewSeconds(60)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (Exception e) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid LiveKit webhook signature"
            );
        }

        Object shaClaim = claims.get("sha256");

        if (shaClaim == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "LiveKit webhook token is missing the sha256 claim"
            );
        }

        String expected = Base64.getEncoder().encodeToString(
                sha256(rawBody == null ? "" : rawBody)
        );

        boolean matches = MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                shaClaim.toString().getBytes(StandardCharsets.UTF_8)
        );

        if (!matches) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "LiveKit webhook body checksum mismatch"
            );
        }
    }

    private byte[] sha256(String body) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(body.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
