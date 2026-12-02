package com.scare.backend.domain.user;

import com.scare.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;
import java.util.Objects;

@Entity
@Table(name = "users", uniqueConstraints = @UniqueConstraint(
        name = "uk_users_provider_provider_id", columnNames = {"provider", "provider_id"}))
public class UserEntity extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = true)
    private String password;

    private String nickname;

    @Enumerated(EnumType.STRING)
    private Gender gender;

    /** Height in centimeters. */
    private Double height;

    /** Weight in kilograms. */
    private Double weight;

    private LocalDate birthDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UserStatus status = UserStatus.ACTIVE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Provider provider = Provider.LOCAL;

    @Column(name = "provider_id")
    private String providerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role = Role.ROLE_USER;

    @Column(nullable = false)
    private Boolean emailVerified = false;

    protected UserEntity() {
    }

    /** The password must already be encoded before creating a user. */
    public UserEntity(String email, String encodedPassword) {
        this(email, encodedPassword, UserStatus.ACTIVE, Provider.LOCAL, null);
    }

    /** A social account may have no password; local signup validates it in AuthService. */
    public UserEntity(String email, String encodedPassword, UserStatus status, Provider provider, String providerId) {
        this.email = email;
        this.password = encodedPassword;
        this.status = Objects.requireNonNull(status, "status");
        this.provider = Objects.requireNonNull(provider, "provider");
        this.providerId = providerId;
    }

    public Long getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPassword() {
        return password;
    }

    public Role getRole() {
        return role;
    }

    public Boolean getEmailVerified() {
        return emailVerified;
    }

    public String getNickname() { return nickname; }

    public Gender getGender() { return gender; }

    public Double getHeight() { return height; }

    public Double getWeight() { return weight; }

    public LocalDate getBirthDate() { return birthDate; }

    public UserStatus getStatus() { return status; }

    public Provider getProvider() { return provider; }

    public String getProviderId() { return providerId; }

    /** Null values leave existing profile data unchanged. */
    public void updateProfile(String nickname, Gender gender, Double height, Double weight, LocalDate birthDate) {
        if (nickname != null) {
            this.nickname = nickname;
        }
        if (gender != null) {
            this.gender = gender;
        }
        if (height != null) {
            this.height = height;
        }
        if (weight != null) {
            this.weight = weight;
        }
        if (birthDate != null) {
            this.birthDate = birthDate;
        }
    }

    /** The replacement password must already be encoded. */
    public void changePassword(String encodedPassword) {
        this.password = encodedPassword;
    }

    public void linkGoogle(String subject) {
        provider = Provider.GOOGLE;
        providerId = Objects.requireNonNull(subject);
    }

    public void withdraw() {
        status = UserStatus.WITHDRAWN;
    }

    public void verifyEmail() {
        emailVerified = true;
    }
}
