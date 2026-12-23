package com.example.ecommerce.controller;

import com.example.ecommerce.models.dto.request.ReviewRequest;
import com.example.ecommerce.models.dto.response.ProductReviewsResponse;
import com.example.ecommerce.models.dto.response.ReviewResponse;
import com.example.ecommerce.service.ReviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

// Numeric ids only: otherwise /api/products/slug/reviews would match here instead of the slug lookup.
@RestController
@RequestMapping("/api/products/{id:\\d+}/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @GetMapping
    public ResponseEntity<ProductReviewsResponse> getReviews(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(reviewService.getReviews(id, page, size));
    }

    @PutMapping("/mine")
    public ResponseEntity<ReviewResponse> saveMyReview(
            @PathVariable Long id,
            @Valid @RequestBody ReviewRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(reviewService.saveReview(authentication.getName(), id, request));
    }

    @DeleteMapping("/mine")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> deleteMyReview(@PathVariable Long id, Authentication authentication) {
        reviewService.deleteReview(authentication.getName(), id);
        return ResponseEntity.noContent().build();
    }
}
