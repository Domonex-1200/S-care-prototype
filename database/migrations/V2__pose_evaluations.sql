-- Durable job and result; existing immutable record payload contains the optional measurement object.
CREATE TABLE public.pose_evaluations (
    record_id bigint PRIMARY KEY REFERENCES public.exercise_records(id),
    owner_id bigint NOT NULL REFERENCES public.users(id),
    status varchar(40) NOT NULL,
    lease_until timestamp(6) with time zone,
    lease_token varchar(36),
    attempts integer NOT NULL DEFAULT 0,
    result_json text,
    ai_json text,
    CONSTRAINT ck_pose_evaluation_attempts CHECK (attempts >= 0),
    CONSTRAINT ck_pose_evaluation_status CHECK (status IN
        ('QUEUED', 'RUNNING', 'READY', 'INSUFFICIENT_MEASUREMENTS', 'AWAITING_RULE_APPROVAL', 'FAILED', 'CANCELLED'))
);
CREATE INDEX ix_pose_evaluation_queue ON public.pose_evaluations(status, lease_until);
