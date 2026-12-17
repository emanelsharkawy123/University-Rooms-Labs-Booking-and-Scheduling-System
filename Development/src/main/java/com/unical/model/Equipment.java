package com.unical.model;

import java.util.Objects;

public record Equipment(Integer equipmentId, Integer resourceId, String equipmentName,
                        String description, int quantity) {
    public Equipment {
        Objects.requireNonNull(resourceId, "resourceId");
        Objects.requireNonNull(equipmentName, "equipmentName");
        if (equipmentName.isBlank()) {
            throw new IllegalArgumentException("equipmentName must not be blank");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
