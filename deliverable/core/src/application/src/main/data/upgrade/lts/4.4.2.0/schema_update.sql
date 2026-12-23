--
-- SPDX-FileCopyrightText: Copyright SConnect, Inc.
-- SPDX-License-Identifier: BUSL-1.1
--

-- PBI-01 Slice 1: simulation_model / simulation_task / simulation_outbox (idempotent).
-- Every statement is repeat-safe: running this file twice on the same database must be a no-op.

-- SIMULATION PBI-01 SCHEMA START (idempotent, mirrored in dao/src/main/resources/sql/schema-entities.sql)

CREATE TABLE IF NOT EXISTS simulation_model (
    id uuid NOT NULL PRIMARY KEY,
    tenant_id uuid NOT NULL,
    name varchar(128) NOT NULL,
    source_type varchar(32) NOT NULL,
    built_in_case varchar(32),
    format varchar(32) NOT NULL,
    object_key varchar(512) NOT NULL,
    sha256 varchar(64) NOT NULL,
    size_bytes bigint NOT NULL,
    bus_count integer NOT NULL,
    branch_count integer NOT NULL,
    generator_count integer NOT NULL,
    deleted boolean NOT NULL DEFAULT false,
    created_by uuid,
    created_time bigint NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_simulation_model_tenant_id ON simulation_model(tenant_id);

CREATE TABLE IF NOT EXISTS simulation_task (
    id uuid NOT NULL PRIMARY KEY,
    tenant_id uuid NOT NULL,
    model_id uuid NOT NULL,
    model_sha256 varchar(64) NOT NULL,
    name varchar(128) NOT NULL,
    task_type varchar(64) NOT NULL,
    status varchar(32) NOT NULL,
    progress_percent integer NOT NULL DEFAULT 0,
    parameters_json text NOT NULL,
    summary_json text,
    result_object_key varchar(512),
    result_sha256 varchar(64),
    diagram_sld_key varchar(512),
    diagram_nad_key varchar(512),
    error_code varchar(32),
    error_reason varchar(64),
    error_message text,
    error_retryable boolean,
    engine_json text,
    trace_id varchar(64) NOT NULL,
    created_by uuid,
    created_time bigint NOT NULL,
    started_time bigint,
    finished_time bigint,
    duration_ms bigint,
    updated_time bigint NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_simulation_task_tenant_id ON simulation_task(tenant_id);
CREATE INDEX IF NOT EXISTS idx_simulation_task_model_id ON simulation_task(model_id);
CREATE INDEX IF NOT EXISTS idx_simulation_task_tenant_created_time ON simulation_task(tenant_id, created_time);

CREATE TABLE IF NOT EXISTS simulation_outbox (
    id uuid NOT NULL PRIMARY KEY,
    task_id uuid NOT NULL UNIQUE,
    topic varchar(128) NOT NULL,
    message_key varchar(64) NOT NULL,
    payload_json text NOT NULL,
    status varchar(32) NOT NULL,
    attempt integer NOT NULL DEFAULT 0,
    created_time bigint NOT NULL,
    updated_time bigint NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_simulation_outbox_status ON simulation_outbox(status);

-- SIMULATION PBI-01 SCHEMA END
