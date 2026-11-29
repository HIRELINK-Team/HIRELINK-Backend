-- Temporary demo metadata survives the 30-minute signup session for explicit reset.
-- Remove through a NEW migration after demo cleanup, never edit applied migrations.
CREATE TABLE temporary_onboarding_demo (
    singleton BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    provider_user_id VARCHAR(255) NOT NULL UNIQUE,
    refresh_token TEXT NOT NULL
);
