package com.example.ecommerce.models.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** A public review. The author is a first name and last initial only; reviewers are never identifiable by email. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ReviewResponse {
    private Long id;
    private Integer rating;
    private String title;
    private String comment;
    private String author;
    private Boolean verifiedPurchase;
    private Instant createdAt;
    private Instant updatedAt;
}
