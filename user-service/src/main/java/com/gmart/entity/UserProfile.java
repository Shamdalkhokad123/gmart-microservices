package com.gmart.entity;

import jakarta.persistence.*;
import java.util.Date;

@Entity
@Table(name = "user_profiles")
public class UserProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "cust_id", nullable = false, unique = true)
    private Long custId;

    // Common fields (all roles)
    @Column(length = 500)
    private String bio;

    @Column(length = 500)
    private String avatarUrl;

    @Column(length = 20)
    private String preferredLanguage;

    @Column(length = 20)
    private String dateOfBirth;

    @Column(length = 20)
    private String gender;

    @Column(nullable = false)
    private boolean emailNotifications = true;

    @Column(nullable = false)
    private boolean smsNotifications = true;

    // Customer preferences / choices / likes
    @Column(length = 40)
    private String dietaryPreference;

    @Column(length = 500)
    private String favoriteCategories;

    @Column(length = 30)
    private String preferredPayment;

    @Column(length = 40)
    private String preferredDeliverySlot;

    @Column(length = 20)
    private String householdSize;

    @Column(length = 500)
    private String shoppingNotes;

    // Rider fields
    @Column(length = 40)
    private String vehicleType;

    @Column(length = 40)
    private String vehicleNumber;

    @Column(length = 60)
    private String licenseNumber;

    @Column(length = 120)
    private String serviceArea;

    @Column(length = 40)
    private String emergencyContact;

    @Column(length = 30)
    private String availabilityStatus;

    // Store owner / staff fields
    @Column(length = 80)
    private String jobTitle;

    @Column(length = 40)
    private String workShift;

    @Column(length = 30)
    private String businessPhone;

    // Super admin fields
    @Column(length = 80)
    private String department;

    @Column(length = 80)
    private String supportHandle;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date updatedAt = new Date();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getCustId() { return custId; }
    public void setCustId(Long custId) { this.custId = custId; }
    public String getBio() { return bio; }
    public void setBio(String bio) { this.bio = bio; }
    public String getAvatarUrl() { return avatarUrl; }
    public void setAvatarUrl(String avatarUrl) { this.avatarUrl = avatarUrl; }
    public String getPreferredLanguage() { return preferredLanguage; }
    public void setPreferredLanguage(String preferredLanguage) { this.preferredLanguage = preferredLanguage; }
    public String getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(String dateOfBirth) { this.dateOfBirth = dateOfBirth; }
    public String getGender() { return gender; }
    public void setGender(String gender) { this.gender = gender; }
    public boolean isEmailNotifications() { return emailNotifications; }
    public void setEmailNotifications(boolean emailNotifications) { this.emailNotifications = emailNotifications; }
    public boolean isSmsNotifications() { return smsNotifications; }
    public void setSmsNotifications(boolean smsNotifications) { this.smsNotifications = smsNotifications; }
    public String getDietaryPreference() { return dietaryPreference; }
    public void setDietaryPreference(String dietaryPreference) { this.dietaryPreference = dietaryPreference; }
    public String getFavoriteCategories() { return favoriteCategories; }
    public void setFavoriteCategories(String favoriteCategories) { this.favoriteCategories = favoriteCategories; }
    public String getPreferredPayment() { return preferredPayment; }
    public void setPreferredPayment(String preferredPayment) { this.preferredPayment = preferredPayment; }
    public String getPreferredDeliverySlot() { return preferredDeliverySlot; }
    public void setPreferredDeliverySlot(String preferredDeliverySlot) { this.preferredDeliverySlot = preferredDeliverySlot; }
    public String getHouseholdSize() { return householdSize; }
    public void setHouseholdSize(String householdSize) { this.householdSize = householdSize; }
    public String getShoppingNotes() { return shoppingNotes; }
    public void setShoppingNotes(String shoppingNotes) { this.shoppingNotes = shoppingNotes; }
    public String getVehicleType() { return vehicleType; }
    public void setVehicleType(String vehicleType) { this.vehicleType = vehicleType; }
    public String getVehicleNumber() { return vehicleNumber; }
    public void setVehicleNumber(String vehicleNumber) { this.vehicleNumber = vehicleNumber; }
    public String getLicenseNumber() { return licenseNumber; }
    public void setLicenseNumber(String licenseNumber) { this.licenseNumber = licenseNumber; }
    public String getServiceArea() { return serviceArea; }
    public void setServiceArea(String serviceArea) { this.serviceArea = serviceArea; }
    public String getEmergencyContact() { return emergencyContact; }
    public void setEmergencyContact(String emergencyContact) { this.emergencyContact = emergencyContact; }
    public String getAvailabilityStatus() { return availabilityStatus; }
    public void setAvailabilityStatus(String availabilityStatus) { this.availabilityStatus = availabilityStatus; }
    public String getJobTitle() { return jobTitle; }
    public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }
    public String getWorkShift() { return workShift; }
    public void setWorkShift(String workShift) { this.workShift = workShift; }
    public String getBusinessPhone() { return businessPhone; }
    public void setBusinessPhone(String businessPhone) { this.businessPhone = businessPhone; }
    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }
    public String getSupportHandle() { return supportHandle; }
    public void setSupportHandle(String supportHandle) { this.supportHandle = supportHandle; }
    public Date getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Date updatedAt) { this.updatedAt = updatedAt; }
}
