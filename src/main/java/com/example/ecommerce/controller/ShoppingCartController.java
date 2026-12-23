package com.example.ecommerce.controller;

import com.example.ecommerce.models.dto.response.CartItemResponse;
import com.example.ecommerce.service.ShoppingCartService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/cart")
@RequiredArgsConstructor
public class ShoppingCartController {

    private final ShoppingCartService shoppingCartService;

    @PostMapping("/add")
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<CartItemResponse> addToCart(
            @RequestParam Long productId,
            @RequestParam Integer quantity,
            Authentication authentication) {
        String userEmail = authentication.getName();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(shoppingCartService.addToCart(userEmail, productId, quantity));
    }

    @PutMapping("/update")
    public ResponseEntity<CartItemResponse> updateCartItem(
            @RequestParam Long productId,
            @RequestParam Integer quantity,
            Authentication authentication) {
        String userEmail = authentication.getName();
        return ResponseEntity.ok(shoppingCartService.updateCartItem(userEmail, productId, quantity));
    }

    @DeleteMapping("/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> removeFromCart(
            @RequestParam Long productId,
            Authentication authentication) {
        String userEmail = authentication.getName();
        shoppingCartService.removeFromCart(userEmail, productId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    public ResponseEntity<List<CartItemResponse>> getCart(Authentication authentication) {
        String userEmail = authentication.getName();
        return ResponseEntity.ok(shoppingCartService.getUserCart(userEmail));
    }

    @DeleteMapping("/clear")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> clearCart(Authentication authentication) {
        String userEmail = authentication.getName();
        shoppingCartService.clearCart(userEmail);
        return ResponseEntity.noContent().build();
    }
}
