CREATE TABLE company_member_email_verification (
 company_member_id uuid PRIMARY KEY REFERENCES company_member(company_member_id),
 company_name varchar(255) NOT NULL,
 applicant_name varchar(100) NOT NULL,
 company_email varchar(320) NOT NULL,
 business_registration_number varchar(10) NOT NULL,
 code_hash varchar(64),
 code_salt varchar(64),
 code_expires_at timestamptz,
 last_sent_at timestamptz,
 send_window_started_at timestamptz,
 send_count integer NOT NULL DEFAULT 0,
 attempt_count integer NOT NULL DEFAULT 0,
 verified_at timestamptz
);
