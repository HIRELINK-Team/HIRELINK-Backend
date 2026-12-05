ALTER TABLE job_posting
    ADD COLUMN default_image_number INTEGER;

UPDATE job_posting
SET default_image_number = floor(random() * 20 + 1)::INTEGER
WHERE default_image_number IS NULL;

ALTER TABLE job_posting
    ALTER COLUMN default_image_number SET NOT NULL,
    ALTER COLUMN default_image_number SET DEFAULT floor(random() * 20 + 1)::INTEGER,
    ADD CONSTRAINT ck_job_posting_default_image_number
        CHECK (default_image_number BETWEEN 1 AND 20);
