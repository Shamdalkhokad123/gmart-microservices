package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.dto.ProfileDtos;
import com.gmart.service.ProfileService;
import com.gmart.web.BusinessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/profile")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<ProfileDtos.ProfileView>> me(Authentication auth) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Profile loaded",
                    profileService.getMyProfile(auth.getName())));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @PutMapping("/me")
    public ResponseEntity<ApiResponse<ProfileDtos.ProfileView>> updateMe(
            Authentication auth,
            @RequestBody ProfileDtos.UpdateProfileRequest req) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Profile updated successfully",
                    profileService.updateMyProfile(auth.getName(), req)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }
}
