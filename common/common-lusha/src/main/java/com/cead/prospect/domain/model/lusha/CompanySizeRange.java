package com.cead.prospect.domain.model.lusha;

import com.cead.prospect.exception.ValidationException;
import io.swagger.v3.oas.annotations.media.Schema;

/** An employee-count band, e.g. 51–500. Both bounds are inclusive. */
@Schema(name = "CompanySizeRange", description = "Employee-count band. Both bounds are inclusive.")
public record CompanySizeRange(
        @Schema(description = "Lowest employee count.", example = "51") Integer min,
        @Schema(description = "Highest employee count.", example = "500") Integer max) {

    public CompanySizeRange {
        if (min == null && max == null) {
            throw new ValidationException("A company size range needs at least min or max.");
        }
        if (min != null && min < 0) {
            throw new ValidationException("Company size min must not be negative.");
        }
        if (min != null && max != null && min > max) {
            throw new ValidationException(
                    "Company size min (%d) must not exceed max (%d).".formatted(min, max));
        }
    }
}
