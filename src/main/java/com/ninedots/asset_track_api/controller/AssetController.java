package com.ninedots.asset_track_api.controller;

import com.ninedots.asset_track_api.dto.AssetResponse;
import com.ninedots.asset_track_api.dto.PagedResponse;
import com.ninedots.asset_track_api.service.AssetService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/assets")
@RequiredArgsConstructor
public class AssetController {

    private final AssetService assetService;

    @GetMapping
    public ResponseEntity<PagedResponse<AssetResponse>> getAssets(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "id") String sortBy,
            @RequestParam(defaultValue = "asc") String sortDir,
            @RequestParam(required = false) String updatedSince
    ) {
        return ResponseEntity.ok(assetService.getAssets(page, size, sortBy, sortDir, updatedSince));
    }
}
