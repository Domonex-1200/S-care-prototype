package com.scare.backend.domain.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.jpa.repository.JpaRepository;

@Entity
@Table(name = "profile_photos")
class ProfilePhoto {
    @Id
    @Column(name = "user_id")
    private Long userId;
    @Column(name = "image_base64", nullable = false, columnDefinition = "text")
    private String imageBase64;

    protected ProfilePhoto() {}

    ProfilePhoto(long userId, String imageBase64) {
        this.userId = userId;
        this.imageBase64 = imageBase64;
    }

    String imageBase64() { return imageBase64; }
}

interface ProfilePhotoRepository extends JpaRepository<ProfilePhoto, Long> {}
