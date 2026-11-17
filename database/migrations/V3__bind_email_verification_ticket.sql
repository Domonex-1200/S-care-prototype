-- Existing verified flags cannot authorize signup without a newly issued proof.
ALTER TABLE email_verifications ADD COLUMN failed_attempts integer NOT NULL DEFAULT 0;
ALTER TABLE email_verifications ADD COLUMN verification_ticket_hash varchar(64);
