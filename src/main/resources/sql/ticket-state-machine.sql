-- Ticket state machine migration.
-- Run this against the application database before deploying the workflow code.

alter table ticket
    add column assignee_id bigint null comment '当前处理人ID',
    add column assigned_at datetime null comment '最近分派时间',
    add column update_time datetime null comment '最近更新时间',
    add column closed_at datetime null comment '关闭时间',
    add column cancelled_at datetime null comment '取消时间',
    add column version int not null default 0 comment '乐观锁版本';

-- Existing data compatibility:
-- old 3 = completed -> new 4 = closed
-- old 4 = cancelled -> new 5 = cancelled
update ticket set status = 5 where status = 4;
update ticket set status = 4, closed_at = coalesce(closed_at, update_time, create_time) where status = 3;
update ticket set update_time = coalesce(update_time, create_time);

create table if not exists ticket_status_history (
    id bigint primary key auto_increment,
    ticket_id bigint not null,
    from_status int null,
    to_status int not null,
    action varchar(32) not null,
    operator_id bigint not null,
    operator_role varchar(32) null,
    assignee_id bigint null,
    reason varchar(500) null,
    create_time datetime not null,
    index idx_ticket_status_history_ticket_id (ticket_id),
    index idx_ticket_status_history_create_time (create_time)
) comment '工单状态流转历史';
