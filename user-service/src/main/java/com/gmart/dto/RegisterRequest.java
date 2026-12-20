package com.gmart.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class RegisterRequest {

    private Long custId;

    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 50)
    private String username;

    @NotBlank(message = "Full Name is required")
    private String fullName;

    private Long mobileNo;

    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email format")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(min = 6, message = "Password must be at least 6 characters")
    private String passWord;

    private String address;

    // Optional initial choices, likes and preferences collected during sign-up
    private String dietaryPreference;
    private java.util.List<String> favoriteCategories;
    private String preferredLanguage;
    private String preferredPayment;
    private String preferredDeliverySlot;
    private String householdSize;
    private String shoppingNotes;
    private Boolean emailNotifications;
    private Boolean smsNotifications;

    public RegisterRequest() {
    }

    public RegisterRequest(Long custId, String username, String fullName, Long mobileNo, String email, String passWord, String address) {
        this.custId = custId;
        this.username = username;
        this.fullName = fullName;
        this.mobileNo = mobileNo;
        this.email = email;
        this.passWord = passWord;
        this.address = address;
    }

    public Long getCustId() {
        return custId;
    }

    public void setCustId(Long custId) {
        this.custId = custId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public Long getMobileNo() {
        return mobileNo;
    }

    public void setMobileNo(Long mobileNo) {
        this.mobileNo = mobileNo;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassWord() {
        return passWord;
    }

    public void setPassWord(String passWord) {
        this.passWord = passWord;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getDietaryPreference() { return dietaryPreference; }
    public void setDietaryPreference(String dietaryPreference) { this.dietaryPreference = dietaryPreference; }
    public java.util.List<String> getFavoriteCategories() { return favoriteCategories; }
    public void setFavoriteCategories(java.util.List<String> favoriteCategories) { this.favoriteCategories = favoriteCategories; }
    public String getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(String preferredLanguage) { this.preferredLanguage = preferredLanguage; }
    public String getPreferredPayment() { return preferredPayment; }
    public void setPreferredPayment(String preferredPayment) { this.preferredPayment = preferredPayment; }
    public String getPreferredDeliverySlot() { return preferredDeliverySlot; }
    public void setPreferredDeliverySlot(String preferredDeliverySlot) { this.preferredDeliverySlot = preferredDeliverySlot; }
    public String getHouseholdSize() { return householdSize; }
    public void setHouseholdSize(String householdSize) { this.householdSize = householdSize; }
    public String getShoppingNotes() { return shoppingNotes; }
    public void setShoppingNotes(String shoppingNotes) { this.shoppingNotes = shoppingNotes; }
    public Boolean getEmailNotifications() { return emailNotifications; }
    public void setEmailNotifications(Boolean emailNotifications) { this.emailNotifications = emailNotifications; }
    public Boolean getSmsNotifications() { return smsNotifications; }
    public void setSmsNotifications(Boolean smsNotifications) { this.smsNotifications = smsNotifications; }
}
