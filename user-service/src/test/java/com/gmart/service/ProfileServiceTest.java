package com.gmart.service;

import com.gmart.dto.ProfileDtos;
import com.gmart.dto.RegisterRequest;
import com.gmart.entity.User;
import com.gmart.entity.UserProfile;
import com.gmart.repository.UserProfileRepository;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class ProfileServiceTest {

    @Test
    void customerProfilePreservesCategoriesWithCommasAndBlocksRoleFields() {
        UserRepository users = Mockito.mock(UserRepository.class);
        UserProfileRepository profiles = Mockito.mock(UserProfileRepository.class);
        ProfileService svc = new ProfileService(users, profiles);

        User u = new User(1L, "alice", "Alice", 9876543210L, "alice@test.com", "hash", "Home", Roles.CUSTOMER);
        when(users.findByUsername("alice")).thenReturn(Optional.of(u));
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(profiles.findByCustId(1L)).thenReturn(Optional.empty());
        when(profiles.save(any(UserProfile.class))).thenAnswer(inv -> inv.getArgument(0));

        var req = new ProfileDtos.UpdateProfileRequest(
                "Alice K", 9999988888L, "12 MG Road",
                "Love fresh produce", "https://example.com/a.png", "English", "1995-05-10", "Female",
                true, false,
                "Veg", List.of("Fruits & Vegetables", "Dairy, Bread & Eggs"), "UPI / Online", "Morning", "3-4", "Ring bell",
                "Bike", "MH12AB1234", "DL-123", "Indiranagar", "98765", "Available",
                "Manager", "Full day", "080123",
                "Ops", "@ops"
        );

        var out = svc.updateMyProfile("alice", req);
        assertEquals("Alice K", out.fullName());
        assertEquals(List.of("Fruits & Vegetables", "Dairy, Bread & Eggs"), out.favoriteCategories());
        assertEquals("Veg", out.dietaryPreference());
        assertFalse(out.smsNotifications());
        // Customer cannot populate rider / staff / admin fields
        assertNull(out.vehicleNumber());
        assertNull(out.jobTitle());
        assertNull(out.department());
    }

    @Test
    void riderCanSaveVehicleAndAvailabilityAndInvalidAvatarRejected() {
        UserRepository users = Mockito.mock(UserRepository.class);
        UserProfileRepository profiles = Mockito.mock(UserProfileRepository.class);
        ProfileService svc = new ProfileService(users, profiles);

        User u = new User(2L, "ravi", "Ravi", 9876543211L, "ravi@test.com", "hash", "BLR", Roles.RIDER);
        when(users.findByUsername("ravi")).thenReturn(Optional.of(u));
        when(users.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(profiles.findByCustId(2L)).thenReturn(Optional.empty());
        when(profiles.save(any(UserProfile.class))).thenAnswer(inv -> inv.getArgument(0));

        var bad = new ProfileDtos.UpdateProfileRequest(
                null, null, null, null, "javascript:alert(1)", null, null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null, null,
                null, null, null, null, null
        );
        assertEquals(400, assertThrows(BusinessException.class, () -> svc.updateMyProfile("ravi", bad)).getStatus());

        var good = new ProfileDtos.UpdateProfileRequest(
                "Ravi Kumar", null, null, null, null, "Hindi", null, null, true, true,
                null, null, null, null, null, null,
                "EV Scooter", "KA01EV9999", "KA01-2022-999", "Koramangala", "9990001112", "Available",
                null, null, null, null, null
        );
        var out = svc.updateMyProfile("ravi", good);
        assertEquals("EV Scooter", out.vehicleType());
        assertEquals("KA01EV9999", out.vehicleNumber());
        assertEquals("Available", out.availabilityStatus());
        assertNull(out.dietaryPreference());
    }

    @Test
    void switchingTheLanguageKeepsTheRestOfTheProfile() {
        UserRepository users = Mockito.mock(UserRepository.class);
        UserProfileRepository profiles = Mockito.mock(UserProfileRepository.class);
        ProfileService svc = new ProfileService(users, profiles);
        when(users.findByUsername("sam")).thenReturn(Optional.of(
                new User(3L, "sam", "Sam", 9000000000L, "sam@test.com", "hash", "Pune", Roles.CUSTOMER)));
        UserProfile p = new UserProfile();
        p.setBio("Hello");
        when(profiles.findByCustId(3L)).thenReturn(Optional.of(p));

        assertEquals("Hindi", svc.updateLanguage("sam", "Hindi", true));
        assertEquals("Hindi", svc.updateLanguage("sam", "Kannada", true), "an earlier choice stays");
        assertEquals("Kannada", svc.updateLanguage("sam", "Kannada", false));
        assertEquals("Kannada", p.getPreferredLanguage());
        assertEquals("Hello", p.getBio());
        for (String bad : new String[]{"French", "", null}) {
            assertEquals(400, assertThrows(BusinessException.class, () -> svc.updateLanguage("sam", bad, false)).getStatus());
        }
        when(profiles.findByCustId(3L)).thenReturn(Optional.empty());
        assertEquals("Marathi", svc.updateLanguage("sam", "Marathi", true));
    }

    @Test
    void registrationPreferencesSavedOnSignup() {
        UserRepository users = Mockito.mock(UserRepository.class);
        UserProfileRepository profiles = Mockito.mock(UserProfileRepository.class);
        ProfileService svc = new ProfileService(users, profiles);

        User u = new User(3L, "sam", "Sam", 9000000000L, "sam@test.com", "hash", "Pune", Roles.CUSTOMER);
        when(profiles.findByCustId(3L)).thenReturn(Optional.empty());
        final UserProfile[] saved = new UserProfile[1];
        when(profiles.save(any(UserProfile.class))).thenAnswer(inv -> {
            saved[0] = inv.getArgument(0);
            return saved[0];
        });

        RegisterRequest r = new RegisterRequest();
        r.setDietaryPreference("Vegan");
        r.setFavoriteCategories(List.of("Snacks & Munchies", "Drinks & Juices"));
        r.setPreferredLanguage("Marathi");
        svc.saveRegistrationPreferences(u, r);

        assertNotNull(saved[0]);
        assertEquals(3L, saved[0].getCustId());
        assertEquals("Vegan", saved[0].getDietaryPreference());
        assertEquals("Snacks & Munchies|Drinks & Juices", saved[0].getFavoriteCategories());
    }
}
