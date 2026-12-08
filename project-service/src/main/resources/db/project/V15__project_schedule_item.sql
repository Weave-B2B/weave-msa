-- 작업 일정 달력에 PM이 직접 등록하는 일정(이름·기간)
CREATE TABLE project_schedule_item (
    schedule_item_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id uuid NOT NULL REFERENCES project(project_id) ON DELETE CASCADE,
    name varchar(100) NOT NULL,
    start_date date NOT NULL,
    end_date date NOT NULL,
    created_by uuid NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    CONSTRAINT ck_project_schedule_item_period CHECK (end_date >= start_date)
);
CREATE INDEX ix_project_schedule_item_project ON project_schedule_item(project_id, start_date);
