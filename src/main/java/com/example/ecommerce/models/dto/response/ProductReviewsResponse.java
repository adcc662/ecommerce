package com.example.ecommerce.models.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;

import java.math.BigDecimal;

/** The average and count cover every review of the product, not only the returned page. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductReviewsResponse {
    private BigDecimal averageRating;
    private long reviewCount;
    private Page<ReviewResponse> reviews;
}
