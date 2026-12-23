package com.example.ecommerce.service;

import com.example.ecommerce.models.dto.request.ChangePasswordRequest;
import com.example.ecommerce.models.dto.request.ProfileRequest;
import com.example.ecommerce.models.dto.response.ProfileResponse;

public interface UserService {

    ProfileResponse getProfile(String email);

    ProfileResponse updateProfile(String email, ProfileRequest request);

    /**
     * Sets a new password and revokes every token issued before. A wrong current password
     * counts as a failed login for the email and address.
     */
    void changePassword(String email, ChangePasswordRequest request, String clientIp);
}
