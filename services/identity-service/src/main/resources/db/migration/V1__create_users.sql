CREATE TABLE users (
    id            uuid         PRIMARY KEY,                 -- becomes the token subject
    email         varchar(254) NOT NULL,
    password_hash varchar(100) NOT NULL,                    -- BCrypt, never the password
    display_name  varchar(80)  NOT NULL,
    role          varchar(16)  NOT NULL,
    created_at    timestamptz  NOT NULL,
    -- The name is referenced in code: a violation means the email is already registered
    CONSTRAINT users_email_key UNIQUE (email),
    CONSTRAINT users_email_lower_case CHECK (email = lower(email)),
    CONSTRAINT users_role_known CHECK (role IN ('RIDER', 'DRIVER', 'ADMIN'))
);
