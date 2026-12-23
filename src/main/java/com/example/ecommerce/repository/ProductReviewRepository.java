package com.example.ecommerce.repository;

import com.example.ecommerce.models.entity.ProductReview;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProductReviewRepository extends JpaRepository<ProductReview, Long> {
    List<ProductReview> findByProductId(Long productId);
    List<ProductReview> findByUserId(Long userId);
    Optional<ProductReview> findByProductIdAndUserId(Long productId, Long userId);

    @Query("SELECT AVG(r.rating) FROM ProductReview r WHERE r.product.id = :productId")
    Double getAverageRatingByProductId(@Param("productId") Long productId);

    /** Fetches the authors with the reviews, so a page costs no extra query per review. */
    @Query(value = "SELECT r FROM ProductReview r JOIN FETCH r.user WHERE r.product.id = :productId "
            + "ORDER BY r.createdAt DESC, r.id DESC",
            countQuery = "SELECT COUNT(r) FROM ProductReview r WHERE r.product.id = :productId")
    Page<ProductReview> findPageByProductId(@Param("productId") Long productId, Pageable pageable);

    /**
     * Creates or replaces the customer's review in one statement, so two identical requests at the same moment
     * both succeed. created_at is kept on replace. The purchase counts as verified only with a DELIVERED order.
     */
    @Modifying
    @Query(value = """
            INSERT INTO product_reviews
                (product_id, user_id, rating, title, comment, is_verified_purchase, created_at, updated_at)
            VALUES (:productId, :userId, :rating, :title, :comment,
                EXISTS (SELECT 1 FROM orders o JOIN order_items i ON i.order_id = o.id
                        WHERE o.user_id = :userId AND i.product_id = :productId AND o.order_status = 'DELIVERED'),
                CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON CONFLICT (product_id, user_id) DO UPDATE SET
                rating = EXCLUDED.rating, title = EXCLUDED.title, comment = EXCLUDED.comment,
                is_verified_purchase = EXCLUDED.is_verified_purchase, updated_at = CURRENT_TIMESTAMP
            """, nativeQuery = true)
    void upsert(@Param("productId") Long productId, @Param("userId") Long userId, @Param("rating") Integer rating,
                @Param("title") String title, @Param("comment") String comment);

    @Modifying
    @Query("DELETE FROM ProductReview r WHERE r.product.id = :productId AND r.user.id = :userId")
    int deleteReview(@Param("productId") Long productId, @Param("userId") Long userId);
}
