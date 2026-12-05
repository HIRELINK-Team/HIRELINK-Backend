ALTER TABLE student_profile
    DROP CONSTRAINT ck_student_profile_image_number;

UPDATE student_profile
SET profile_image_number = floor(random() * 20 + 1)::INTEGER
WHERE profile_image_number > 20;

ALTER TABLE student_profile
    ALTER COLUMN profile_image_number SET DEFAULT floor(random() * 20 + 1)::INTEGER,
    ADD CONSTRAINT ck_student_profile_image_number
        CHECK (profile_image_number BETWEEN 1 AND 20);
