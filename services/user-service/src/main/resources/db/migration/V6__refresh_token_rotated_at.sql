-- When the token was last exchanged for a new one. Tells a rotated token (which a client may
-- repeat for a few seconds after losing the answer) from one revoked by logout or a reset.
ALTER TABLE refresh_tokens ADD COLUMN rotated_at TIMESTAMPTZ;
