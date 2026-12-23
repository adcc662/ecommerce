package com.example.ecommerce.models.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Units to add (positive) or remove (negative); a relative change cannot undo sales the way a total would. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class StockChangeRequest {

    @NotNull(message = "change is required")
    private Integer change;
}
