CREATE TABLE meal_diaries (
    user_id BIGINT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    revision BIGINT NOT NULL CHECK (revision >= 1),
    payload TEXT NOT NULL,
    applied_imports TEXT NOT NULL
);
