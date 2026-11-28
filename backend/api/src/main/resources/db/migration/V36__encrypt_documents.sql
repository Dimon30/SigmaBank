-- Envelope-encrypted payloads. Existing documents are migrated by the application before serving requests.
alter table documents add column wrapped_file_key bytea;
alter table documents add column encrypted_metadata bytea;
