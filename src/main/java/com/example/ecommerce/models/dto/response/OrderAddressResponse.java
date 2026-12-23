package com.example.ecommerce.models.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderAddressResponse {
    private String streetAddress;
    private String apartment;
    private String city;
    private String stateProvince;
    private String postalCode;
    private String country;
}
