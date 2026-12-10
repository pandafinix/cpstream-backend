package com.cpstream.backend.stream;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/streams")
@RequiredArgsConstructor
public class StreamController {

    private final StreamService streamService;
    private final ThumbnailService thumbnailService;

    @GetMapping
    public List<StreamResponse> getAllStreams(
            @RequestParam(required = false) String viewerId
    ) {
        return streamService.getAllStreams(viewerId);
    }

    @GetMapping("/live")
    public List<StreamResponse> getLiveStreams(
            @RequestParam(required = false) String viewerId
    ) {
        return streamService.getLiveStreams(viewerId);
    }

    @GetMapping("/search")
    public List<StreamResponse> searchStreams(
            @RequestParam String term,
            @RequestParam(required = false) String viewerId
    ) {
        return streamService.searchStreams(term, viewerId);
    }

    /**
     * Authenticated streamer uploads a thumbnail image for their own
     * stream (multipart/form-data, field name "file", max 2 MB,
     * PNG/JPEG/WebP/GIF). The file is stored on the server and the
     * stream's thumbnailUrl is updated to the public /uploads path.
     */
    @PostMapping("/{streamId}/thumbnail")
    public StreamResponse uploadThumbnail(
            @PathVariable String streamId,
            @RequestParam("file") MultipartFile file,
            @AuthenticationPrincipal Jwt jwt
    ) {
        String externalUserId = jwt.getSubject();

        String previousThumbnailUrl =
                streamService.getOwnedThumbnailUrl(streamId, externalUserId);

        String newThumbnailUrl = thumbnailService.store(file);

        StreamUpdateRequest request = new StreamUpdateRequest();
        request.setThumbnailUrl(newThumbnailUrl);

        StreamResponse response = streamService.updateStream(
                streamId,
                request,
                externalUserId
        );

        thumbnailService.deleteIfLocal(previousThumbnailUrl);

        return response;
    }

    @PatchMapping("/{streamId}")
    public StreamResponse updateStream(
            @PathVariable String streamId,
            @RequestBody StreamUpdateRequest request,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return streamService.updateStream(
                streamId,
                request,
                jwt.getSubject()
        );
    }

    @GetMapping("/user/{username}")
    public StreamResponse getStreamByUsername(
            @PathVariable String username
    ) {
        return streamService.getStreamByUsername(username);
    }

    @GetMapping("/user/{username}/keys")
    public StreamKeysResponse getStreamKeysByUsername(
            @PathVariable String username,
            @AuthenticationPrincipal Jwt jwt
    ) {
        return streamService.getStreamKeysByUsername(
                username,
                jwt.getSubject()
        );
    }
}