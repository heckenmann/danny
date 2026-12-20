-- Native skills keep their existing content. Imported skills keep only searchable metadata and a managed revision reference.
ALTER TABLE skills ADD COLUMN imported_bundle_name VARCHAR(64);
ALTER TABLE skills ADD COLUMN imported_bundle_path VARCHAR(240);
ALTER TABLE skills ADD COLUMN imported_bundle_description VARCHAR(2048);

ALTER TABLE skills ADD CONSTRAINT uq_skills_imported_bundle_name UNIQUE (imported_bundle_name);
ALTER TABLE skills ADD CONSTRAINT uq_skills_imported_bundle_path UNIQUE (imported_bundle_path);
ALTER TABLE skills ADD CONSTRAINT chk_skills_imported_bundle_metadata CHECK (
    (
        imported_bundle_name IS NULL
        AND imported_bundle_path IS NULL
        AND imported_bundle_description IS NULL
    )
    OR
    (
        imported_bundle_name IS NOT NULL
        AND imported_bundle_path IS NOT NULL
        AND imported_bundle_description IS NOT NULL
        AND CHAR_LENGTH(imported_bundle_name) > 0
        AND imported_bundle_name = LOWER(imported_bundle_name)
        AND CHAR_LENGTH(imported_bundle_path) > 0
        AND CHAR_LENGTH(TRIM(imported_bundle_description)) > 0
        AND CHAR_LENGTH(content) = 0
    )
);
