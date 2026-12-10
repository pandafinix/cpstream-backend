package com.cpstream.backend.stream;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.UUID;

/**
 * Stores stream thumbnail uploads on the local filesystem under
 * {@code app.upload-dir} (default ./uploads). In Kubernetes this
 * directory is backed by a persistent volume; files are served
 * publicly from /uploads/** by the web layer.
 */
@Service
@RequiredArgsConstructor
public class ThumbnailService {

    private static final long MAX_FILE_SIZE_BYTES = 2L * 1024 * 1024; // 2 MB

    private static final Map<String, String> ALLOWED_CONTENT_TYPES = Map.of(
            "image/png", "png",
            "image/jpeg", "jpg",
            "image/webp", "webp",
            "image/gif", "gif"
    );

    @Value("${app.upload-dir:./uploads}")
    private String uploadDir;

    public Path uploadRoot() {
        try {
            Path root = Paths.get(uploadDir).toAbsolutePath().normalize();
            Files.createDirectories(root);
            return root;
        } catch (IOException e) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Upload directory is not writable",
                    e
            );
        }
    }

    /**
     * Validates and stores the uploaded image.
     *
     * @return the public path of the stored file (e.g. /uploads/uuid.png)
     */
    public String store(MultipartFile file) {

        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File is required");
        }

        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "Thumbnail must be at most 2 MB");
        }

        String contentType = file.getContentType() == null
                ? ""
                : file.getContentType().toLowerCase().trim();

        String extension = ALLOWED_CONTENT_TYPES.get(contentType);

        if (extension == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Only PNG, JPEG, WebP or GIF images are allowed"
            );
        }

        String filename = UUID.randomUUID() + "." + extension;
        Path root = uploadRoot();
        Path target = root.resolve(filename).normalize();

        if (!target.startsWith(root)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid file path");
        }

        try (InputStream in = file.getInputStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Failed to store thumbnail",
                    e
            );
        }

        return "/uploads/" + filename;
    }

    /**
     * Best-effort cleanup of a previously stored local thumbnail.
     * External URLs and paths outside the upload directory are ignored.
     */
    public void deleteIfLocal(String thumbnailUrl) {

        if (thumbnailUrl == null || !thumbnailUrl.startsWith("/uploads/")) {
            return;
        }

        String filename = thumbnailUrl.substring("/uploads/".length());

        if (filename.isBlank()
                || filename.contains("/")
                || filename.contains("..")) {
            return;
        }

        try {
            Path root = uploadRoot();
            Path target = root.resolve(filename).normalize();

            if (target.startsWith(root)) {
                Files.deleteIfExists(target);
            }
        } catch (Exception ignored) {
            // Best effort cleanup - never fail the request because of this.
        }
    }
}
