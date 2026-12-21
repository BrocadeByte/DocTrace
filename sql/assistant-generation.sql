-- 增量迁移，历史消息保持已完成。使用同一事务安装约束和索引。
ALTER TABLE assistant_messages
    ADD COLUMN IF NOT EXISTS status VARCHAR(32) NOT NULL DEFAULT 'COMPLETED',
    ADD COLUMN IF NOT EXISTS run_id UUID,
    ADD COLUMN IF NOT EXISTS parent_message_id BIGINT,
    ADD COLUMN IF NOT EXISTS error_message TEXT,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMP NOT NULL DEFAULT now();

CREATE UNIQUE INDEX IF NOT EXISTS uk_assistant_generating ON assistant_messages(session_id)
    WHERE role = 'ASSISTANT' AND status = 'GENERATING';
CREATE UNIQUE INDEX IF NOT EXISTS uk_assistant_run ON assistant_messages(run_id) WHERE run_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_assistant_parent ON assistant_messages(parent_message_id) WHERE parent_message_id IS NOT NULL;
