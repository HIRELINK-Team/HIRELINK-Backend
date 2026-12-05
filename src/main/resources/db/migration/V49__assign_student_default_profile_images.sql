ALTER TABLE student_profile
    ADD COLUMN profile_image_number INTEGER;

UPDATE student_profile
SET profile_image_number = floor(random() * 37 + 1)::INTEGER
WHERE profile_image_number IS NULL;

ALTER TABLE student_profile
    ALTER COLUMN profile_image_number SET NOT NULL,
    ALTER COLUMN profile_image_number SET DEFAULT floor(random() * 37 + 1)::INTEGER,
    ADD CONSTRAINT ck_student_profile_image_number
        CHECK (profile_image_number BETWEEN 1 AND 37);
