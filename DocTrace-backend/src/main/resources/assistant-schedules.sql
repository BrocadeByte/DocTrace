CREATE TABLE IF NOT EXISTS assistant_schedules (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(100) NOT NULL,
    prompt TEXT NOT NULL,
    tool_mode VARCHAR(16) NOT NULL,
    group_id BIGINT,
    rule JSONB NOT NULL,
    session_id BIGINT REFERENCES assistant_sessions(id) ON DELETE SET NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    pause_reason TEXT,
    next_run_at TIMESTAMPTZ,
    revision BIGINT NOT NULL DEFAULT 1,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    CHECK ((tool_mode = 'CHAT' AND group_id IS NULL) OR
           (tool_mode = 'KB_SEARCH' AND group_id IS NOT NULL))
);
CREATE INDEX IF NOT EXISTS idx_schedules_due ON assistant_schedules(next_run_at, id)
    WHERE status = 'ACTIVE' AND NOT deleted;
CREATE INDEX IF NOT EXISTS idx_schedules_user ON assistant_schedules(user_id, id);

CREATE TABLE IF NOT EXISTS assistant_schedule_runs (
    id BIGSERIAL PRIMARY KEY,
    schedule_id BIGINT NOT NULL REFERENCES assistant_schedules(id) ON DELETE CASCADE,
    scheduled_at TIMESTAMPTZ NOT NULL,
    manual BOOLEAN NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    group_id BIGINT,
    session_id BIGINT REFERENCES assistant_sessions(id) ON DELETE SET NULL,
    message_id BIGINT REFERENCES assistant_messages(id) ON DELETE SET NULL,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    error_message TEXT,
    read_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_schedule_occurrence ON assistant_schedule_runs(schedule_id,scheduled_at)
    WHERE NOT manual;
CREATE UNIQUE INDEX IF NOT EXISTS uk_schedule_busy ON assistant_schedule_runs(schedule_id)
    WHERE status IN ('PENDING','RUNNING');
CREATE INDEX IF NOT EXISTS idx_schedule_history ON assistant_schedule_runs(schedule_id,id DESC);
CREATE INDEX IF NOT EXISTS idx_schedule_session ON assistant_schedule_runs(session_id, group_id);
