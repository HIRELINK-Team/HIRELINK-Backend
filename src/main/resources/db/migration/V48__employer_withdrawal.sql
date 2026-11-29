ALTER TABLE user_account
    ADD COLUMN employer_recovery_consented BOOLEAN,
    ADD COLUMN employer_withdrawal_reasons VARCHAR(150),
    ADD COLUMN employer_withdrawal_other_reason VARCHAR(100);

-- Student retention remains three years. Employer cleanup completes at finalization.
ALTER TABLE user_account DROP CONSTRAINT ck_user_retention_state;
ALTER TABLE user_account ADD CONSTRAINT ck_user_retention_state CHECK (
    (withdrawal_finalized_at IS NULL AND withdrawal_retain_until IS NULL AND retained_data_purged_at IS NULL)
    OR (withdrawal_finalized_at IS NOT NULL AND withdrawal_retain_until IS NOT NULL
        AND withdrawn_at IS NOT NULL
        AND (withdrawal_retain_until > withdrawal_finalized_at
            OR (role = 'EMPLOYER' AND withdrawal_retain_until = withdrawal_finalized_at
                AND retained_data_purged_at IS NOT NULL))
        AND (retained_data_purged_at IS NULL OR retained_data_purged_at >= withdrawal_retain_until)));

ALTER TABLE user_account ADD CONSTRAINT ck_employer_withdrawal_fields CHECK (
    (employer_recovery_consented IS NULL AND employer_withdrawal_reasons IS NULL
        AND employer_withdrawal_other_reason IS NULL)
    OR (role = 'EMPLOYER' AND withdrawal_requested_at IS NOT NULL AND withdrawn_at IS NOT NULL
        AND employer_recovery_consented IS NOT NULL));

-- Keep relationship IDs for the student's employment history, erase business identifiers.
ALTER TABLE workplace ADD COLUMN personal_data_purged_at TIMESTAMPTZ;
ALTER TABLE workplace ALTER COLUMN workplace_name DROP NOT NULL,
    ALTER COLUMN business_registration_number DROP NOT NULL,
    ALTER COLUMN workplace_address DROP NOT NULL,
    ALTER COLUMN latitude DROP NOT NULL,
    ALTER COLUMN longitude DROP NOT NULL,
    ALTER COLUMN employee_count_range DROP NOT NULL;
ALTER TABLE workplace ADD CONSTRAINT ck_workplace_personal_data CHECK (
    (personal_data_purged_at IS NULL AND workplace_name IS NOT NULL
        AND business_registration_number IS NOT NULL AND workplace_address IS NOT NULL
        AND latitude IS NOT NULL AND longitude IS NOT NULL AND employee_count_range IS NOT NULL)
    OR (personal_data_purged_at IS NOT NULL AND workplace_name IS NULL
        AND representative_name IS NULL AND business_registration_file_key IS NULL
        AND business_registration_number IS NULL AND workplace_address IS NULL
        AND workplace_base_address IS NULL AND workplace_address_detail IS NULL
        AND latitude IS NULL AND longitude IS NULL AND employee_count_range IS NULL));
