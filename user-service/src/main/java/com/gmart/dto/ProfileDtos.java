package com.gmart.dto;

import java.util.Date;
import java.util.List;

public class ProfileDtos {

    public record ProfileView(
            Long custId,
            String username,
            String fullName,
            Long mobileNo,
            String email,
            String address,
            String role,
            Integer storeId,
            // Common
            String bio,
            String avatarUrl,
            String preferredLanguage,
            String dateOfBirth,
            String gender,
            boolean emailNotifications,
            boolean smsNotifications,
            // Customer choices / likes
            String dietaryPreference,
            List<String> favoriteCategories,
            String preferredPayment,
            String preferredDeliverySlot,
            String householdSize,
            String shoppingNotes,
            // Rider
            String vehicleType,
            String vehicleNumber,
            String licenseNumber,
            String serviceArea,
            String emergencyContact,
            String availabilityStatus,
            // Store owner / staff
            String jobTitle,
            String workShift,
            String businessPhone,
            // Super admin
            String department,
            String supportHandle,
            Date updatedAt
    ) {}

    public record UpdateProfileRequest(
            String fullName,
            Long mobileNo,
            String address,
            // Common
            String bio,
            String avatarUrl,
            String preferredLanguage,
            String dateOfBirth,
            String gender,
            Boolean emailNotifications,
            Boolean smsNotifications,
            // Customer
            String dietaryPreference,
            List<String> favoriteCategories,
            String preferredPayment,
            String preferredDeliverySlot,
            String householdSize,
            String shoppingNotes,
            // Rider
            String vehicleType,
            String vehicleNumber,
            String licenseNumber,
            String serviceArea,
            String emergencyContact,
            String availabilityStatus,
            // Store owner / staff
            String jobTitle,
            String workShift,
            String businessPhone,
            // Super admin
            String department,
            String supportHandle
    ) {}
}
