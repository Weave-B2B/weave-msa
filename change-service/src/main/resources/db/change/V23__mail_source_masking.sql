ALTER TABLE request_source
    ADD COLUMN mail_masking_status VARCHAR(16),
    ADD COLUMN mail_masked_body TEXT,
    ADD CONSTRAINT ck_mail_masked_body CHECK (
        mail_masked_body IS NULL OR (mail_masking_status IS NOT NULL AND mail_masking_status = 'MASKED')
    );
