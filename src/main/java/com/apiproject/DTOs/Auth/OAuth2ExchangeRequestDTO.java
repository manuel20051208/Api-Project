package com.apiproject.DTOs.Auth;

/** Body de POST /api/auth/oauth2/exchange: el ?code= que trajo la redireccion de Google. */
public record OAuth2ExchangeRequestDTO(String code) {
}
