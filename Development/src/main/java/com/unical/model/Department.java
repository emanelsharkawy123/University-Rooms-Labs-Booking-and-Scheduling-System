package com.unical.model;

/** Department catalog row. A null id means the row has not been inserted yet. */
public record Department(Integer departmentId, String departmentName, String description, boolean active) { }
