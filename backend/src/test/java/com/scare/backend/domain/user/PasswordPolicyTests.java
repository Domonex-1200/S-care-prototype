package com.scare.backend.domain.user;

import com.scare.backend.domain.user.dto.PasswordChangeRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyTests {
    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            "Abcde1!",                 // Seven characters.
            "Abcdefghijklmnopqrs1!",    // Twenty-one characters.
            "abcdefgh1!", "ABCDEFGH1!", "1234567!", "Abcdefgh!", "Abcdefgh1",
            "Abcdef1 ", "Abc def1!", "Abcdef1!\t", "Abcdef1!\n", "Abcdef1!한", "        "
    })
    void invalidNewPasswordsAreRejected(String password) {
        var violations = validator.validate(new PasswordChangeRequest("Current1!", password));
        assertFalse(violations.isEmpty());
        assertTrue(violations.stream().allMatch(v -> v.getPropertyPath().toString().equals("newPassword")));
    }

    @ParameterizedTest
    @CsvSource({"Abcdef1!, 8", "Abcdefghijklmnopqr1!, 20", "Abcdef1~, 8"})
    void validNewPasswordsIncludeExactLengthAndPrintableAsciiBoundaries(String password, int length) {
        assertEquals(length, password.length());
        assertTrue(validator.validate(new PasswordChangeRequest("Current1!", password)).isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"a, 72, false", "a, 73, true", "한, 24, false", "한, 25, true"})
    void bcryptLimitCountsUtf8Bytes(String character, int repetitions, boolean exceedsLimit) {
        assertEquals(exceedsLimit, PasswordPolicy.exceedsBcryptLimit(character.repeat(repetitions)));
    }
}
