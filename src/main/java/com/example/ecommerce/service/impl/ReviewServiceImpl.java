package com.example.ecommerce.service.impl;

import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.request.ReviewRequest;
import com.example.ecommerce.models.dto.response.ProductReviewsResponse;
import com.example.ecommerce.models.dto.response.ReviewResponse;
import com.example.ecommerce.models.entity.ProductReview;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.repository.ProductRepository;
import com.example.ecommerce.repository.ProductReviewRepository;
import com.example.ecommerce.repository.UserRepository;
import com.example.ecommerce.service.ReviewService;
import com.example.ecommerce.util.Paging;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReviewServiceImpl implements ReviewService {

    private final ProductReviewRepository reviewRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;

    @Override
    public ProductReviewsResponse getReviews(Long productId, int page, int size) {
        requireActiveProduct(productId);
        Page<ReviewResponse> reviews = reviewRepository
                .findPageByProductId(productId, Paging.of(page, size, Sort.unsorted()))
                .map(ReviewServiceImpl::toResponse);
        Double average = reviewRepository.getAverageRatingByProductId(productId);
        BigDecimal rounded = average == null ? null : BigDecimal.valueOf(average).setScale(1, RoundingMode.HALF_UP);
        return new ProductReviewsResponse(rounded, reviews.getTotalElements(), reviews);
    }

    @Override
    @Transactional
    public ReviewResponse saveReview(String userEmail, Long productId, ReviewRequest request) {
        requireActiveProduct(productId);
        User user = user(userEmail);
        reviewRepository.upsert(productId, user.getId(), request.getRating(), request.getTitle(),
                request.getComment());
        return reviewRepository.findByProductIdAndUserId(productId, user.getId())
                .map(ReviewServiceImpl::toResponse)
                .orElseThrow();
    }

    @Override
    @Transactional
    public void deleteReview(String userEmail, Long productId) {
        requireActiveProduct(productId);
        if (reviewRepository.deleteReview(productId, user(userEmail).getId()) == 0) {
            throw new ResourceNotFoundException("Review not found");
        }
    }

    private void requireActiveProduct(Long productId) {
        if (productRepository.findByIdAndIsActiveTrue(productId).isEmpty()) {
            throw new ResourceNotFoundException("Product not found");
        }
    }

    private User user(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private static ReviewResponse toResponse(ProductReview review) {
        User user = review.getUser();
        return ReviewResponse.builder()
                .id(review.getId())
                .rating(review.getRating())
                .title(review.getTitle())
                .comment(review.getComment())
                .author(author(user.getFirstName(), user.getLastName()))
                .verifiedPurchase(review.getIsVerifiedPurchase())
                .createdAt(review.getCreatedAt())
                .updatedAt(review.getUpdatedAt())
                .build();
    }

    /** "Ana G.": the initial is taken by code point, so characters outside the BMP are not cut in half. */
    private static String author(String firstName, String lastName) {
        String last = lastName.strip();
        return last.isEmpty() ? firstName : firstName + " " + Character.toString(last.codePointAt(0)) + ".";
    }
}
