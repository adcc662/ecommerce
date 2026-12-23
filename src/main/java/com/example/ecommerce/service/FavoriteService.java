package com.example.ecommerce.service;

import com.example.ecommerce.models.dto.response.ProductResponse;
import org.springframework.data.domain.Page;

public interface FavoriteService {
    Page<ProductResponse> getFavorites(String userEmail, int page, int size);
    void addFavorite(String userEmail, Long productId);
    void removeFavorite(String userEmail, Long productId);
}
