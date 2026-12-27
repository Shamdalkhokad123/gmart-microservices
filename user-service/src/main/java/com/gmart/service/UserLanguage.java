package com.gmart.service;

import com.gmart.entity.UserProfile;
import com.gmart.repository.UserProfileRepository;
import com.gmart.repository.UserRepository;
import org.springframework.stereotype.Component;

/** The language someone reads GMart in, from their profile. */
@Component
public class UserLanguage {

    private final UserRepository users;
    private final UserProfileRepository profiles;

    public UserLanguage(UserRepository users, UserProfileRepository profiles) {
        this.users = users;
        this.profiles = profiles;
    }

    /** "en", "hi", "mr" or "kn". */
    public String of(String username) {
        return users.findByUsername(username).flatMap(u -> profiles.findByCustId(u.getCustId()))
                .map(UserProfile::getPreferredLanguage).map(Phrases::code).orElse(Phrases.ENGLISH);
    }
}
