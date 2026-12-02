CREATE TABLE password_recovery_codes (
    email_key VARCHAR(64) PRIMARY KEY,
    code_hash VARCHAR(60) NOT NULL,
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    failed_attempts INTEGER NOT NULL,
    consumed BOOLEAN NOT NULL
);
