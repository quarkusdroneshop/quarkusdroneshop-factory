-- 受け付けた指図。同じ workOrderId は実行せず、同じ応答を返す
create table jobs (
  work_order_id varchar(128) primary key,
  order_id      varchar(128) not null,
  line_item_id  varchar(128) not null,
  result        varchar(16)  not null,
  reason        varchar(16),
  rule_version  varchar(32)  not null
);
-- 模擬設備の状態。再起動後に続きから進める
create table sim_job (
  job          varchar(128) primary key,
  payload      varchar(4000) not null,
  seq          bigint not null,
  prio         int not null,
  virtual_line boolean not null,
  step         int not null,
  running      boolean not null,
  ends_at      timestamp with time zone,
  done         boolean not null,
  slot         varchar(8)
);
create table sim_slot (
  slot  varchar(8) primary key,
  color varchar(4)
);
create table sim_station (
  station    varchar(8) primary key,
  state      varchar(8) not null,
  error_code varchar(32)
);
create table sim_fault (
  name varchar(32) primary key,
  arg  varchar(8)
);
create table outbox (
  id      uuid primary key,
  seq     bigint not null,
  topic   varchar(128) not null,
  msg_key varchar(128) not null,
  format  varchar(8) not null,
  payload varchar(8000) not null,
  sent    boolean not null
);
