package com.ninedots.asset_track_api.service;

import com.ninedots.asset_track_api.exception.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class PhotoStorageService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp", ".heic", ".gif");

    private final Path uploadRoot;

    public PhotoStorageService(@Value("${app.storage.upload-dir:uploads/audit-photos}") String uploadDir) {
        this.uploadRoot = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.uploadRoot);
        } catch (IOException ex) {
            throw new IllegalStateException("Could not initialize photo upload directory: " + this.uploadRoot, ex);
        }
    }

    public record StoredPhoto(String filename, String contentType, long sizeBytes) {
    }

    public StoredPhoto storeAuditPhoto(UUID auditId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Inspection photo is required and must not be empty");
        }

        String contentType = file.getContentType();
        String extension = resolveExtension(file.getOriginalFilename(), contentType);

        boolean validMime = contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("image/");
        boolean validExt = ALLOWED_EXTENSIONS.contains(extension);
        if (!validMime && !validExt) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Uploaded file must be an image (JPG, PNG, WEBP, HEIC)");
        }

        String resolvedContentType = validMime ? contentType : inferContentType(extension);
        String filename = auditId.toString() + extension;
        Path destination = this.uploadRoot.resolve(filename).normalize();
        if (!destination.startsWith(this.uploadRoot)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid photo filename");
        }

        try {
            Files.createDirectories(this.uploadRoot);
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to save inspection photo");
        }

        return new StoredPhoto(filename, resolvedContentType, file.getSize());
    }

    public Resource loadPhotoAsResource(String filename) {
        Path filePath = this.uploadRoot.resolve(filename).normalize();
        if (!filePath.startsWith(this.uploadRoot) || !Files.exists(filePath)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Inspection photo not found");
        }
        try {
            Resource resource = new UrlResource(filePath.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Inspection photo not readable");
            }
            return resource;
        } catch (MalformedURLException ex) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Inspection photo not found");
        }
    }

    private static String resolveExtension(String originalFilename, String contentType) {
        if (originalFilename != null) {
            int dotIdx = originalFilename.lastIndexOf('.');
            if (dotIdx >= 0 && dotIdx < originalFilename.length() - 1) {
                String ext = originalFilename.substring(dotIdx).toLowerCase(Locale.ROOT);
                if (ALLOWED_EXTENSIONS.contains(ext)) {
                    return ext;
                }
            }
        }
        if (contentType != null) {
            return switch (contentType.toLowerCase(Locale.ROOT)) {
                case "image/png" -> ".png";
                case "image/webp" -> ".webp";
                case "image/heic", "image/heif" -> ".heic";
                case "image/gif" -> ".gif";
                default -> ".jpg";
            };
        }
        return ".jpg";
    }

    private static String inferContentType(String extension) {
        return switch (extension) {
            case ".png" -> "image/png";
            case ".webp" -> "image/webp";
            case ".heic" -> "image/heic";
            case ".gif" -> "image/gif";
            default -> "image/jpeg";
        };
    }
}
