-- V3: every entry is private, so the public/private switch goes away.
-- With no such column, no bug can ever turn an entry public.
ALTER TABLE entries DROP COLUMN is_public;
