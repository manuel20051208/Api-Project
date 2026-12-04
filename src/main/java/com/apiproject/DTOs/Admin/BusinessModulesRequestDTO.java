package com.apiproject.DTOs.Admin;

/** PATCH /api/user/business-modules: que maneja el negocio (al menos uno en true). */
public record BusinessModulesRequestDTO(Boolean storeEnabled, Boolean servicesEnabled) {
}
