package com.cead.platform.api.dto;

/** {@code POST /billing/products} - {@code action} is "add" or "remove". */
public record ManageProductRequest(String product, String action) {}
