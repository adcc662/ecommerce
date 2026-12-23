package com.example.ecommerce.repository;

import com.example.ecommerce.models.entity.Favorite;
import com.example.ecommerce.models.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FavoriteRepository extends JpaRepository<Favorite, Long> {
    List<Favorite> findByUserId(Long userId);
    Optional<Favorite> findByUserIdAndProductId(Long userId, Long productId);
    boolean existsByUserIdAndProductId(Long userId, Long productId);

    @Query(value = "SELECT f.product FROM Favorite f WHERE f.user.id = :userId AND f.product.isActive = true "
            + "ORDER BY f.createdAt DESC, f.id DESC",
            countQuery = "SELECT COUNT(f) FROM Favorite f WHERE f.user.id = :userId AND f.product.isActive = true")
    Page<Product> findActiveProducts(@Param("userId") Long userId, Pageable pageable);

    /** One statement, so two identical requests at the same moment both succeed. */
    @Modifying
    @Query(value = "INSERT INTO favorites (user_id, product_id) VALUES (:userId, :productId) "
            + "ON CONFLICT (user_id, product_id) DO NOTHING", nativeQuery = true)
    void addIfAbsent(@Param("userId") Long userId, @Param("productId") Long productId);

    @Modifying
    @Query("DELETE FROM Favorite f WHERE f.user.id = :userId AND f.product.id = :productId")
    void deleteFavorite(@Param("userId") Long userId, @Param("productId") Long productId);
}
