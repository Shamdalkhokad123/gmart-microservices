package com.gmart.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** user-service internal API: who a rider is (name, phone, role, store). */
@Component
public class UserClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UserInfo(String username, String fullName, String mobileNo, String role, Integer storeId) {
    }

    private final InternalClient http;

    public UserClient(@Value("${gmart.services.user-url}") String baseUrl,
                      @Value("${gmart.internal.token}") String token,
                      ObjectMapper objectMapper) {
        this.http = new InternalClient("User service", baseUrl, token, objectMapper);
    }

    public UserInfo get(String username) {
        return http.get("/internal/users/{username}", new ParameterizedTypeReference<UserInfo>() {}, username);
    }
}
