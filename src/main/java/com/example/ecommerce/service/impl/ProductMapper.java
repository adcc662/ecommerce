package com.example.ecommerce.service.impl;

import com.example.ecommerce.models.dto.response.ProductResponse;
import com.example.ecommerce.models.entity.Product;
import com.example.ecommerce.models.entity.ProductImage;

import java.util.List;
import java.util.stream.Collectors;

/** Shared by the catalog and favorites, so a product looks the same wherever it is listed. */
final class ProductMapper {

    private ProductMapper() {
    }

    static ProductResponse toResponse(Product product) {
        List<String> imageUrls = product.getImages().stream()
                .map(ProductImage::getImageUrl)
                .collect(Collectors.toList());

        return ProductResponse.builder()
                .id(product.getId())
                .name(product.getName())
                .description(product.getDescription())
                .slug(product.getSlug())
                .sku(product.getSku())
                .price(product.getPrice())
                .discountPrice(product.getDiscountPrice())
                .stockQuantity(product.getStockQuantity())
                .weight(product.getWeight())
                .dimensions(product.getDimensions())
                .isActive(product.getIsActive())
                .subcategoryName(product.getSubcategory().getName())
                .categoryName(product.getSubcategory().getCategory().getName())
                .imageUrls(imageUrls)
                .createdAt(product.getCreatedAt())
                .build();
    }
}
