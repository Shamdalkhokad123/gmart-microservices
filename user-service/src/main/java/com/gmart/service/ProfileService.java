package com.gmart.service;

import com.gmart.dto.ProfileDtos;
import com.gmart.dto.RegisterRequest;
import com.gmart.entity.User;
import com.gmart.entity.UserProfile;
import com.gmart.repository.UserProfileRepository;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class ProfileService {

    private final UserRepository users;
    private final UserProfileRepository profiles;
    private final PasswordEncoder passwordEncoder;
    private PushService push;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setPushService(PushService push) {
        this.push = push;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ProfileService(UserRepository users, UserProfileRepository profiles, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.profiles = profiles;
        this.passwordEncoder = passwordEncoder;
    }

    /** Backwards-compatible constructor for unit tests that don't exercise account deletion. */
    public ProfileService(UserRepository users, UserProfileRepository profiles) {
        this(users, profiles, null);
    }

    /** Rider quick toggle: Online ("Available") / Offline without touching other profile fields. */
    @Transactional
    public ProfileDtos.ProfileView updateAvailability(String username, String status) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new BusinessException("Account not found", 404));
        if (!Roles.RIDER.equals(user.getRole())) {
            throw new BusinessException("Only delivery riders can toggle availability", 403);
        }
        String clean = status == null ? "" : status.trim();
        if (!List.of("Available", "Offline", "On delivery").contains(clean)) {
            throw new BusinessException("Status must be Available, Offline, or On delivery", 400);
        }
        UserProfile p = profiles.findByCustId(user.getCustId()).orElseGet(() -> {
            UserProfile np = new UserProfile();
            np.setCustId(user.getCustId());
            return np;
        });
        p.setAvailabilityStatus(clean);
        p.setUpdatedAt(new Date());
        profiles.save(p);
        return toView(user, p);
    }

    /**
     * The language for alerts and emails, when someone switches it on the site. With {@code onlyIfMissing} an
     * earlier choice stays. Returns the one that counts now.
     */
    @Transactional
    public String updateLanguage(String username, String language, boolean onlyIfMissing) {
        if (language == null || !Phrases.CODES.containsKey(language)) {
            throw new BusinessException("Choose English, Hindi, Marathi or Kannada", 400);
        }
        User user = users.findByUsername(username)
                .orElseThrow(() -> new BusinessException("Account not found", 404));
        UserProfile p = profiles.findByCustId(user.getCustId()).orElseGet(() -> {
            UserProfile np = new UserProfile();
            np.setCustId(user.getCustId());
            return np;
        });
        String current = p.getPreferredLanguage();
        if (language.equals(current) || (onlyIfMissing && current != null && !current.isBlank())) return current;
        p.setPreferredLanguage(language);
        p.setUpdatedAt(new Date());
        profiles.save(p);
        return language;
    }

    /**
     * Self-service account deletion (privacy-safe anonymisation):
     * verifies password, blocks Super Admin lockout, scrubs PII, disables login forever,
     * and preserves custId so historical order/tax records stay valid.
     */
    @Transactional
    public void deleteMyAccount(String username, String currentPassword) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new BusinessException("Account not found", 404));
        if (user.isDeleted()) {
            throw new BusinessException("Account is already deleted", 400);
        }
        if (Roles.SUPER_ADMIN.equals(user.getRole())) {
            throw new BusinessException("Super admin accounts cannot be self-deleted. Ask another super admin.", 403);
        }
        if (currentPassword == null || currentPassword.isBlank()) {
            throw new BusinessException("Enter your current password to confirm account deletion", 400);
        }
        String stored = user.getPassWord();
        boolean matches = stored != null && passwordEncoder.matches(currentPassword.trim(), stored);
        if (!matches) {
            throw new BusinessException("Incorrect password", 400);
        }

        // Scrub PII from user_details & lock out login permanently
        user.setFullName("Deleted User");
        user.setEmail("deleted-" + user.getCustId() + "-" + System.currentTimeMillis() + "@deleted.gmart.local");
        user.setMobileNo(null);
        user.setAddress(null);
        user.setPassWord(passwordEncoder.encode(UUID.randomUUID().toString() + UUID.randomUUID()));
        if (push != null) push.forget(username);
        user.setDeleted(true);
        user.setDeletedAt(new Date());
        users.save(user);

        // Scrub optional profile PII
        profiles.findByCustId(user.getCustId()).ifPresent(p -> {
            p.setBio(null);
            p.setAvatarUrl(null);
            p.setDateOfBirth(null);
            p.setGender(null);
            p.setShoppingNotes(null);
            p.setVehicleNumber(null);
            p.setLicenseNumber(null);
            p.setEmergencyContact(null);
            p.setBusinessPhone(null);
            p.setAvailabilityStatus("Offline");
            p.setEmailNotifications(false);
            p.setSmsNotifications(false);
            p.setUpdatedAt(new Date());
            profiles.save(p);
        });
    }

    public ProfileDtos.ProfileView getMyProfile(String username) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new BusinessException("Account not found", 404));
        UserProfile profile = profiles.findByCustId(user.getCustId()).orElseGet(UserProfile::new);
        return toView(user, profile);
    }

    @Transactional
    public ProfileDtos.ProfileView updateMyProfile(String username, ProfileDtos.UpdateProfileRequest req) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new BusinessException("Account not found", 404));
        if (req == null) {
            throw new BusinessException("Profile data is required", 400);
        }

        // Core account details (never allow changing username, email, role, storeId, or custId)
        if (req.fullName() != null && !req.fullName().trim().isEmpty()) {
            user.setFullName(trimTo(req.fullName(), 120));
        }
        if (req.mobileNo() != null) {
            user.setMobileNo(req.mobileNo());
        }
        if (req.address() != null) {
            user.setAddress(trimToNullable(req.address(), 500));
        }
        users.save(user);

        UserProfile p = profiles.findByCustId(user.getCustId()).orElseGet(() -> {
            UserProfile np = new UserProfile();
            np.setCustId(user.getCustId());
            return np;
        });

        // Common fields for all roles
        p.setBio(trimToNullable(req.bio(), 500));
        p.setAvatarUrl(cleanUrl(req.avatarUrl()));
        p.setPreferredLanguage(trimToNullable(req.preferredLanguage(), 20));
        p.setDateOfBirth(trimToNullable(req.dateOfBirth(), 20));
        p.setGender(trimToNullable(req.gender(), 20));
        if (req.emailNotifications() != null) p.setEmailNotifications(req.emailNotifications());
        if (req.smsNotifications() != null) p.setSmsNotifications(req.smsNotifications());

        String role = user.getRole();
        // Customer preferences & choices
        if (Roles.CUSTOMER.equals(role) || Roles.SUPER_ADMIN.equals(role)) {
            p.setDietaryPreference(trimToNullable(req.dietaryPreference(), 40));
            p.setFavoriteCategories(joinCategories(req.favoriteCategories()));
            p.setPreferredPayment(trimToNullable(req.preferredPayment(), 30));
            p.setPreferredDeliverySlot(trimToNullable(req.preferredDeliverySlot(), 40));
            p.setHouseholdSize(trimToNullable(req.householdSize(), 20));
            p.setShoppingNotes(trimToNullable(req.shoppingNotes(), 500));
        }
        // Rider fields
        if (Roles.RIDER.equals(role)) {
            p.setVehicleType(trimToNullable(req.vehicleType(), 40));
            p.setVehicleNumber(trimToNullable(req.vehicleNumber(), 40));
            p.setLicenseNumber(trimToNullable(req.licenseNumber(), 60));
            p.setServiceArea(trimToNullable(req.serviceArea(), 120));
            p.setEmergencyContact(trimToNullable(req.emergencyContact(), 40));
            p.setAvailabilityStatus(trimToNullable(req.availabilityStatus(), 30));
        }
        // Store owner / staff fields
        if (Roles.STORE_OWNER.equals(role) || Roles.STAFF.equals(role)) {
            p.setJobTitle(trimToNullable(req.jobTitle(), 80));
            p.setWorkShift(trimToNullable(req.workShift(), 40));
            p.setBusinessPhone(trimToNullable(req.businessPhone(), 30));
        }
        // Super admin fields
        if (Roles.SUPER_ADMIN.equals(role)) {
            p.setDepartment(trimToNullable(req.department(), 80));
            p.setSupportHandle(trimToNullable(req.supportHandle(), 80));
        }

        p.setUpdatedAt(new Date());
        profiles.save(p);
        return toView(user, p);
    }

    @Transactional
    public void saveRegistrationPreferences(User user, RegisterRequest req) {
        if (user == null || user.getCustId() == null || req == null) return;
        boolean hasAny = req.getDietaryPreference() != null
                || (req.getFavoriteCategories() != null && !req.getFavoriteCategories().isEmpty())
                || req.getPreferredLanguage() != null
                || req.getPreferredPayment() != null
                || req.getPreferredDeliverySlot() != null
                || req.getHouseholdSize() != null
                || req.getShoppingNotes() != null
                || req.getEmailNotifications() != null
                || req.getSmsNotifications() != null;
        if (!hasAny) return;

        UserProfile p = profiles.findByCustId(user.getCustId()).orElseGet(() -> {
            UserProfile np = new UserProfile();
            np.setCustId(user.getCustId());
            return np;
        });
        p.setDietaryPreference(trimToNullable(req.getDietaryPreference(), 40));
        p.setFavoriteCategories(joinCategories(req.getFavoriteCategories()));
        p.setPreferredLanguage(trimToNullable(req.getPreferredLanguage(), 20));
        p.setPreferredPayment(trimToNullable(req.getPreferredPayment(), 30));
        p.setPreferredDeliverySlot(trimToNullable(req.getPreferredDeliverySlot(), 40));
        p.setHouseholdSize(trimToNullable(req.getHouseholdSize(), 20));
        p.setShoppingNotes(trimToNullable(req.getShoppingNotes(), 500));
        if (req.getEmailNotifications() != null) p.setEmailNotifications(req.getEmailNotifications());
        if (req.getSmsNotifications() != null) p.setSmsNotifications(req.getSmsNotifications());
        p.setUpdatedAt(new Date());
        profiles.save(p);
    }

    private ProfileDtos.ProfileView toView(User u, UserProfile p) {
        return new ProfileDtos.ProfileView(
                u.getCustId(),
                u.getUsername(),
                u.getFullName(),
                u.getMobileNo(),
                u.getEmail(),
                u.getAddress(),
                u.getRole(),
                u.getStoreId(),
                p.getBio(),
                p.getAvatarUrl(),
                p.getPreferredLanguage(),
                p.getDateOfBirth(),
                p.getGender(),
                p.isEmailNotifications(),
                p.isSmsNotifications(),
                p.getDietaryPreference(),
                splitCategories(p.getFavoriteCategories()),
                p.getPreferredPayment(),
                p.getPreferredDeliverySlot(),
                p.getHouseholdSize(),
                p.getShoppingNotes(),
                p.getVehicleType(),
                p.getVehicleNumber(),
                p.getLicenseNumber(),
                p.getServiceArea(),
                p.getEmergencyContact(),
                p.getAvailabilityStatus(),
                p.getJobTitle(),
                p.getWorkShift(),
                p.getBusinessPhone(),
                p.getDepartment(),
                p.getSupportHandle(),
                p.getUpdatedAt()
        );
    }

    private String trimTo(String s, int max) {
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private String trimToNullable(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() > max ? t.substring(0, max) : t;
    }

    private String cleanUrl(String url) {
        String t = trimToNullable(url, 500);
        if (t == null) return null;
        if (t.startsWith("https://") || t.startsWith("http://")) return t;
        throw new BusinessException("Avatar URL must start with http:// or https://", 400);
    }

    private String joinCategories(List<String> list) {
        if (list == null || list.isEmpty()) return null;
        String joined = list.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .collect(Collectors.joining("|"));
        if (joined.isEmpty()) return null;
        return joined.length() > 500 ? joined.substring(0, 500) : joined;
    }

    private List<String> splitCategories(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        return Arrays.stream(raw.split("\\|"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }
}
