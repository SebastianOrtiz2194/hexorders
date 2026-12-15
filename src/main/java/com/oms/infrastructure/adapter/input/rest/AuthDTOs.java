package com.oms.infrastructure.adapter.input.rest;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

public class AuthDTOs {

    public record TokenRequest(
            @NotBlank(message = "Username is mandatory")
            String username,

            @NotBlank(message = "Password is mandatory")
            String password
    ) {}

    public record OAuth2TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("token_type") String tokenType,
            @JsonProperty("expires_in") long expiresIn
    ) {}
}
