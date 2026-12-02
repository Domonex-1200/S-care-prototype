CREATE TABLE profile_photos (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    image_base64 TEXT NOT NULL CHECK (length(image_base64) BETWEEN 1 AND 699052)
);
