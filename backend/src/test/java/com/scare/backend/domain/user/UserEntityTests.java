package com.scare.backend.domain.user;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UserEntityTests {
    @Test
    void nullProfilePatchPreservesAllExistingFields() {
        UserEntity user = new UserEntity("user@example.com", "encoded");
        LocalDate birthDate = LocalDate.of(1990, 1, 2);
        user.updateProfile("nickname", Gender.FEMALE, 165.0, 60.0, birthDate);

        user.updateProfile(null, null, null, null, null);

        assertEquals("nickname", user.getNickname());
        assertEquals(Gender.FEMALE, user.getGender());
        assertEquals(165.0, user.getHeight());
        assertEquals(60.0, user.getWeight());
        assertEquals(birthDate, user.getBirthDate());
        assertEquals(UserStatus.ACTIVE, user.getStatus());
        assertEquals(Provider.LOCAL, user.getProvider());
    }

    @Test
    void newUserHasOptionalProfileFieldsUnset() {
        UserEntity user = new UserEntity("user@example.com", "encoded");
        assertNull(user.getNickname());
        assertNull(user.getGender());
        assertNull(user.getHeight());
        assertNull(user.getWeight());
        assertNull(user.getBirthDate());
        assertNull(user.getProviderId());
    }
}
