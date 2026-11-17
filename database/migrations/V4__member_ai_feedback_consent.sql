CREATE TABLE ai_feedback_consents (
    owner_id bigint PRIMARY KEY REFERENCES users(id),
    enabled boolean NOT NULL DEFAULT false,
    generation bigint NOT NULL DEFAULT 0,
    policy_version varchar(80) NOT NULL,
    updated_at timestamptz NOT NULL
);
ALTER TABLE pose_evaluations ADD COLUMN consent_generation bigint;
ALTER TABLE pose_evaluations ADD COLUMN ai_model varchar(80);
ALTER TABLE pose_evaluations ADD COLUMN ai_prompt_version varchar(40);
ALTER TABLE pose_evaluations ADD COLUMN ai_requested_at timestamptz;
-- Extend the existing PostgreSQL status constraint alongside the new member flow.
ALTER TABLE pose_evaluations DROP CONSTRAINT ck_pose_evaluation_status;
ALTER TABLE pose_evaluations ADD CONSTRAINT ck_pose_evaluation_status CHECK (status IN
    ('QUEUED', 'RUNNING', 'READY', 'INSUFFICIENT_MEASUREMENTS', 'AWAITING_RULE_APPROVAL',
     'FAILED', 'CANCELLED', 'CONSENT_REQUIRED', 'CONFIGURATION_REQUIRED'));
