-- Files can be listed before their complete content has been observed.
ALTER TABLE workspace_files ALTER COLUMN sha256 DROP NOT NULL;
