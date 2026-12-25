-- Spring Modulith 2.x (Spring Boot 4) JpaEventPublication 新增状态机与重试追踪列；
-- 由于 spring.jpa.hibernate.ddl-auto=none，表结构统一由 Flyway 升级维护。
ALTER TABLE public.event_publication
    ADD COLUMN IF NOT EXISTS status character varying(32),
    ADD COLUMN IF NOT EXISTS completion_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS last_resubmission_date timestamp with time zone;

-- 为升级前存量事件记录安全回填状态，避免 Modulith 2.x 按 status 查询时漏判。
UPDATE public.event_publication
SET status = CASE
    WHEN completion_date IS NULL THEN 'PUBLISHED'
    ELSE 'COMPLETED'
END
WHERE status IS NULL;

CREATE INDEX IF NOT EXISTS idx_event_publication_status
    ON public.event_publication (status);

COMMENT ON COLUMN public.event_publication.status IS 'Spring Modulith 2.x 事件投递状态（PUBLISHED/PROCESSING/COMPLETED/FAILED/RESUBMITTED/ABANDONED）';
COMMENT ON COLUMN public.event_publication.completion_attempts IS 'Spring Modulith 2.x 事件完成重试次数';
COMMENT ON COLUMN public.event_publication.last_resubmission_date IS 'Spring Modulith 2.x 最近一次重放时间';
