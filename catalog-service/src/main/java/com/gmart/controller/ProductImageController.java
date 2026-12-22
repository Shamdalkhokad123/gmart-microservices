package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.security.Roles;
import com.gmart.service.ImageStorageService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;

/** Upload and public serving of product images. */
@RestController
@RequestMapping("/products/images")
public class ProductImageController {

    private final ImageStorageService storage;

    public ProductImageController(ImageStorageService storage) {
        this.storage = storage;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<ImageStorageService.StoredImage>> upload(@RequestParam("file") MultipartFile file) {
        ImageStorageService.StoredImage saved = storage.saveProductImage(file);
        return ResponseEntity.ok(ApiResponse.success("Image uploaded", saved));
    }

    @GetMapping("/{filename:.+}")
    public ResponseEntity<byte[]> get(@PathVariable String filename) {
        ImageStorageService.LoadedImage image = storage.loadProductImage(filename);
        return ResponseEntity.ok()
                .contentType(image.mediaType())
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(image.bytes());
    }
}
