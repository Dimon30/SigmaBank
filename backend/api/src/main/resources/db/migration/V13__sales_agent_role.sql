alter table users drop constraint users_role_check;
alter table users add constraint users_role_check
    check (role in ('CLIENT', 'UNDERWRITER', 'HEAD', 'SALES_AGENT'));
alter table users add constraint sales_agent_has_no_company
    check (role <> 'SALES_AGENT' or company_id is null);
