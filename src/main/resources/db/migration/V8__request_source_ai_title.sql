-- Agent 1이 만든 목록용 짧은 제목(공백 포함 20자, #115). 메일 원제목(change_request_title)은 그대로 두고 따로 저장한다
ALTER TABLE public.request_source ADD COLUMN title varchar(20);
