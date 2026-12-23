package com.example.ecommerce.models.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** An address as it was at checkout. Orders keep this copy, so editing the customer's address never changes them. */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class OrderAddress {

    @Column(name = "street_address", nullable = false)
    private String streetAddress;

    @Column(length = 50)
    private String apartment;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(name = "state_province", nullable = false, length = 100)
    private String stateProvince;

    @Column(name = "postal_code", nullable = false, length = 20)
    private String postalCode;

    @Column(nullable = false, length = 100)
    private String country;

    public static OrderAddress copyOf(Address address) {
        return new OrderAddress(address.getStreetAddress(), address.getApartment(), address.getCity(),
                address.getStateProvince(), address.getPostalCode(), address.getCountry());
    }
}
