CREATE TABLE IF NOT EXISTS relay_app.conversation (
    id         UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID         REFERENCES relay_app."user" (id) ON DELETE CASCADE,
    title      VARCHAR(100),
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ
    );

CREATE TABLE IF NOT EXISTS relay_app.conversation_message (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    conversation_id UUID        REFERENCES relay_app.conversation (id) ON DELETE CASCADE,
    issuer          relay_app.message_issuer NOT NULL DEFAULT 'HUMAN',
    content         TEXT        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at      TIMESTAMPTZ,
    updated_at      TIMESTAMPTZ
    );

CREATE INDEX IF NOT EXISTS conversation_user_id_created_at_idx
    ON relay_app.conversation (user_id, created_at);
CREATE INDEX IF NOT EXISTS conversation_message_conversation_id_created_at_idx
    ON relay_app.conversation_message (conversation_id, created_at);
