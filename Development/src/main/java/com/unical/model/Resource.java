package com.unical.model;

public record Resource(Integer resourceId, String resourceName, String resourceCode, ResourceType resourceType,
                       String location, int capacity, ResourceAvailability availabilityStatus, boolean active) { }
