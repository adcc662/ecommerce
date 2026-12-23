package com.example.ecommerce.controller;

import com.example.ecommerce.models.dto.response.ProductResponse;
import com.example.ecommerce.service.FavoriteService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/favorites")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @GetMapping
    public ResponseEntity<Page<ProductResponse>> getFavorites(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            Authentication authentication) {
        return ResponseEntity.ok(favoriteService.getFavorites(authentication.getName(), page, size));
    }

    @PutMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> addFavorite(@PathVariable Long productId, Authentication authentication) {
        favoriteService.addFavorite(authentication.getName(), productId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> removeFavorite(@PathVariable Long productId, Authentication authentication) {
        favoriteService.removeFavorite(authentication.getName(), productId);
        return ResponseEntity.noContent().build();
    }
}
