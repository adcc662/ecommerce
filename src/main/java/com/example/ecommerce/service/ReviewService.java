package com.example.ecommerce.service;

import com.example.ecommerce.models.dto.request.ReviewRequest;
import com.example.ecommerce.models.dto.response.ProductReviewsResponse;
import com.example.ecommerce.models.dto.response.ReviewResponse;

public interface ReviewService {
    ProductReviewsResponse getReviews(Long productId, int page, int size);
    ReviewResponse saveReview(String userEmail, Long productId, ReviewRequest request);
    void deleteReview(String userEmail, Long productId);
}
