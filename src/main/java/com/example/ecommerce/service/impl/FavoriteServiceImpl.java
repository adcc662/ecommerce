package com.example.ecommerce.service.impl;

import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.response.ProductResponse;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.repository.FavoriteRepository;
import com.example.ecommerce.repository.ProductRepository;
import com.example.ecommerce.repository.UserRepository;
import com.example.ecommerce.service.FavoriteService;
import com.example.ecommerce.util.Paging;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FavoriteServiceImpl implements FavoriteService {

    private final FavoriteRepository favoriteRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;

    @Override
    public Page<ProductResponse> getFavorites(String userEmail, int page, int size) {
        return favoriteRepository.findActiveProducts(user(userEmail).getId(), Paging.of(page, size, Sort.unsorted()))
                .map(ProductMapper::toResponse);
    }

    @Override
    @Transactional
    public void addFavorite(String userEmail, Long productId) {
        Long userId = user(userEmail).getId();
        if (productRepository.findByIdAndIsActiveTrue(productId).isEmpty()) {
            throw new ResourceNotFoundException("Product not found");
        }
        favoriteRepository.addIfAbsent(userId, productId);
    }

    @Override
    @Transactional
    public void removeFavorite(String userEmail, Long productId) {
        favoriteRepository.deleteFavorite(user(userEmail).getId(), productId);
    }

    private User user(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
