CREATE TABLE camera (
    id               uuid PRIMARY KEY,
    name             varchar(80) NOT NULL,
    source_encrypted bytea       NOT NULL,
    source_display   text        NOT NULL,
    protocol         varchar(10) NOT NULL,
    running          boolean     NOT NULL,
    created_at       timestamptz NOT NULL,
    version          bigint      NOT NULL DEFAULT 0,

    status           varchar(20) NOT NULL,
    detail           text,
    node             varchar(100),
    attempt          integer     NOT NULL DEFAULT 0,
    reconnects       integer     NOT NULL DEFAULT 0,
    since            timestamptz NOT NULL,
    next_retry_at    timestamptz,

    inbound_bytes    bigint,
    sampled_at       timestamptz,
    progress_at      timestamptz,
    bitrate_kbps     integer,
    viewers          integer,
    codec            varchar(40),
    width            integer,
    height           integer,

    next_check_at    timestamptz
);

COMMENT ON COLUMN camera.next_check_at IS 'When the supervisor looks at this camera next; NULL while it is stopped';

CREATE INDEX camera_next_check_at ON camera (next_check_at) WHERE next_check_at IS NOT NULL;
